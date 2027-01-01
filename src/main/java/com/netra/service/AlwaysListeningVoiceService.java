package com.netra.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.netra.NetraApplication;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.vosk.LibVosk;
import org.vosk.LogLevel;
import org.vosk.Model;
import org.vosk.Recognizer;

import com.netra.ui.FloatingStatusCapsule;

import javax.sound.sampled.*;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * AlwaysListeningVoiceService — 100% Offline & Free Wake-Word Detection using
 * Vosk,
 * paired with RMS-based Voice Activity Detection (VAD), Groq Whisper STT,
 * LangChain4j Agent execution, and a 5-second conversational follow-up window.
 *
 * Runs continuously on a lightweight Java 21 Virtual Thread.
 *
 * Pipeline flow:
 * STANDBY (Vosk keyword detection for "Netra" / "Hey Netra" — 0 API keys
 * required)
 * ↓ (wake word triggered)
 * RECORDING (emits dual-tone chime, records speech until 1.5s RMS silence)
 * ↓ (audio buffer dispatched to Groq Whisper)
 * PROCESSING (Gemini 1.5 Flash agent reasoning + tools)
 * ↓ (response generated)
 * SPEAKING (synthesizes audio through laptop speakers)
 * ↓ (speech ends)
 * FOLLOW_UP (5-second mic listening window for conversational follow-ups)
 * ├─ User speaks within 5s → transitions directly back to RECORDING
 * └─ 5s silence → returns to STANDBY
 */
@Service
public class AlwaysListeningVoiceService {

    private static final Logger log = LoggerFactory.getLogger(AlwaysListeningVoiceService.class);

    private enum VoiceState {
        STANDBY,
        RECORDING,
        PROCESSING,
        SPEAKING,
        FOLLOW_UP,
        SLEEPING
    }

    private final String modelPath;
    private final double silenceThreshold;
    private final int silenceDurationMs;
    private final int followUpWindowMs;

    private final GroqTranscriptionService transcriptionService;
    private final AudioPlayerService audioPlayerService;
    private final NetraConversationService conversationService;
    private final FloatingStatusCapsule statusCapsule;
    private final ObjectMapper objectMapper;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile VoiceState currentState = VoiceState.STANDBY;
    private volatile double rollingAmbientRms = 220.0;
    private volatile byte[] pendingPreBuffer = null;

    private Model voskModel;
    private Recognizer recognizer;
    private TargetDataLine audioLine;

    private final boolean voiceEnabled;

    public AlwaysListeningVoiceService(
            @Value("${netra.voice.enabled:true}") boolean voiceEnabled,
            @Value("${netra.vosk.model-path:models/vosk-model-small-en-us-0.15}") String modelPath,
            @Value("${netra.vad.silence-threshold:600.0}") double silenceThreshold,
            @Value("${netra.vad.silence-duration-ms:1500}") int silenceDurationMs,
            @Value("${netra.follow-up.window-ms:5000}") int followUpWindowMs,
            GroqTranscriptionService transcriptionService,
            AudioPlayerService audioPlayerService,
            NetraConversationService conversationService,
            FloatingStatusCapsule statusCapsule) {
        this.voiceEnabled = voiceEnabled;
        this.modelPath = modelPath;
        this.silenceThreshold = silenceThreshold;
        this.silenceDurationMs = silenceDurationMs;
        this.followUpWindowMs = followUpWindowMs;
        this.transcriptionService = transcriptionService;
        this.audioPlayerService = audioPlayerService;
        this.conversationService = conversationService;
        this.statusCapsule = statusCapsule;
        this.objectMapper = new ObjectMapper();
    }

    @PostConstruct
    public void start() {
        if (!voiceEnabled) {
            log.info("[VoiceService] Voice wake-word listening is DISABLED (netra.voice.enabled=false).");
            return;
        }
        running.set(true);
        Thread.ofVirtual()
                .name("netra-voice-listener")
                .start(this::runVoicePipeline);
    }

    @PreDestroy
    public void stop() {
        running.set(false);
        if (audioLine != null) {
            try {
                audioLine.stop();
                audioLine.close();
            } catch (Exception ignored) {
            }
        }
        if (recognizer != null) {
            try {
                recognizer.close();
            } catch (Exception ignored) {
            }
        }
        if (voskModel != null) {
            try {
                voskModel.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static final String VOSK_MODEL_NAME = "vosk-model-small-en-us-0.15";
    private static final String VOSK_MODEL_URL =
            "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip";

    private void runVoicePipeline() {
        log.info("[VoiceService] Initializing Always-Listening Vosk Pipeline on Java 21 Virtual Thread…");

        File modelDir = resolveOrDownloadVoskModel();
        if (modelDir == null || !modelDir.exists() || !modelDir.isDirectory()) {
            log.warn("[VoiceService] Vosk model unavailable. Voice wake-word will remain on standby.");
            return;
        }

        try {
            initVosk(modelDir);
            initAudioLine();
        } catch (Exception e) {
            log.error("[VoiceService] Failed to initialize Vosk voice engine: {}", e.getMessage(), e);
            return;
        }

        log.info(
                "[VoiceService] NETRA Vosk Wake-Word Engine is ACTIVE (100% Local & Free). Say 'Netra' or 'Hey Netra' to activate.");

        byte[] byteBuffer = new byte[2048];

        while (running.get()) {
            try {
                switch (currentState) {
                    case STANDBY -> handleStandby(byteBuffer);
                    case RECORDING -> handleRecording();
                    case FOLLOW_UP -> handleFollowUp(byteBuffer);
                    case SLEEPING -> handleSleeping(byteBuffer);
                    default -> Thread.sleep(50);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception e) {
                log.error("[VoiceService] Unexpected error in voice loop: {}", e.getMessage(), e);
                try {
                    Thread.sleep(1000);
                } catch (InterruptedException ignored) {
                }
            }
        }
    }

    private static final String WAKE_GRAMMAR =
            "[\"netra\", \"hey netra\", \"wake up netra\", \"jarvis\", \"hey jarvis\", \"nethra\", \"hey nethra\", \"nitro\", \"hey nitro\", \"[unk]\"]";

    private File resolveOrDownloadVoskModel() {
        // 1. Configured path (e.g., bundled ./models/vosk-model-small-en-us-0.15)
        File configured = new File(modelPath);
        if (configured.exists() && configured.isDirectory()) {
            return configured;
        }

        // 2. OS app-data cache (%LOCALAPPDATA%\NETRA\models\... or ~/.local/share/netra/models/...)
        Path cacheRoot = NetraApplication.resolveAppDataDir().resolve("models");
        Path cachedModel = cacheRoot.resolve(VOSK_MODEL_NAME);
        if (Files.isDirectory(cachedModel)) {
            log.info("[VoiceService] Using cached Vosk model at {}", cachedModel);
            return cachedModel.toFile();
        }

        // 3. Auto-download and extract silently on first launch
        log.info("[VoiceService] Vosk model not found locally. Downloading {} to {}…", VOSK_MODEL_NAME, cacheRoot);
        if (statusCapsule != null) {
            statusCapsule.setState(FloatingStatusCapsule.CapsuleState.STANDBY, "Downloading voice model...");
        }
        Path tempZip = null;
        try {
            Files.createDirectories(cacheRoot);
            tempZip = Files.createTempFile(cacheRoot, "vosk_model_", ".zip");

            HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(20))
                    .followRedirects(HttpClient.Redirect.NORMAL)
                    .build();
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(VOSK_MODEL_URL))
                    .timeout(Duration.ofMinutes(5))
                    .GET()
                    .build();
            HttpResponse<Path> response = client.send(request, HttpResponse.BodyHandlers.ofFile(tempZip));
            if (response.statusCode() != 200) {
                log.warn("[VoiceService] Failed to download Vosk model (HTTP {}).", response.statusCode());
                return null;
            }

            unzipSafely(tempZip, cacheRoot);
            if (Files.isDirectory(cachedModel)) {
                log.info("[VoiceService] Vosk model downloaded and cached successfully at {}", cachedModel);
                return cachedModel.toFile();
            }
            log.warn("[VoiceService] Vosk archive extracted but '{}' directory was not found.", cachedModel);
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("[VoiceService] Vosk model download interrupted.");
            return null;
        } catch (Exception e) {
            log.warn("[VoiceService] Could not auto-download Vosk model: {}", e.getMessage());
            return null;
        } finally {
            if (tempZip != null) {
                try {
                    Files.deleteIfExists(tempZip);
                } catch (Exception ignored) {
                }
            }
            if (statusCapsule != null) {
                statusCapsule.setState(FloatingStatusCapsule.CapsuleState.IDLE);
            }
        }
    }

    private void unzipSafely(Path zipFile, Path targetDir) throws Exception {
        Path normalizedRoot = targetDir.toAbsolutePath().normalize();
        try (InputStream is = Files.newInputStream(zipFile);
             ZipInputStream zis = new ZipInputStream(is)) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                Path resolved = normalizedRoot.resolve(entry.getName()).normalize();
                if (!resolved.startsWith(normalizedRoot)) {
                    throw new SecurityException("Blocked unsafe zip entry: " + entry.getName());
                }
                if (entry.isDirectory()) {
                    Files.createDirectories(resolved);
                } else {
                    Files.createDirectories(resolved.getParent());
                    Files.copy(zis, resolved, StandardCopyOption.REPLACE_EXISTING);
                }
                zis.closeEntry();
            }
        }
    }

    private void initVosk(File modelDir) throws Exception {
        LibVosk.setLogLevel(LogLevel.WARNINGS);
        log.info("[VoiceService] Loading Vosk acoustic model from: {}", modelDir.getAbsolutePath());
        this.voskModel = new Model(modelDir.getAbsolutePath());
        // Constrain recognizer with wake-word grammar so Vosk directly maps speech phonemes to "netra" / "hey netra"
        this.recognizer = new Recognizer(voskModel, 16000.0f, WAKE_GRAMMAR);
        log.info("[VoiceService] Vosk acoustic model loaded with custom wake-word grammar successfully.");
    }

    /**
     * Local offline speech-to-text fallback using the loaded Vosk model (unconstrained vocabulary).
     * Used when Groq Whisper is unconfigured, offline, or returns an auth error (e.g., HTTP 401).
     */
    private String transcribeLocallyWithVosk(byte[] pcmData) {
        if (voskModel == null || pcmData == null || pcmData.length < 3200) {
            return "";
        }
        try (Recognizer localRec = new Recognizer(voskModel, 16000.0f)) {
            int offset = 0;
            int chunkSize = 4096;
            while (offset < pcmData.length) {
                int len = Math.min(chunkSize, pcmData.length - offset);
                localRec.acceptWaveForm(java.util.Arrays.copyOfRange(pcmData, offset, offset + len), len);
                offset += len;
            }
            JsonNode node = objectMapper.readTree(localRec.getFinalResult());
            String text = node.path("text").asText("").trim();
            if (!text.isEmpty()) {
                log.info("[VoiceService] Local Vosk STT fallback transcribed: \"{}\"", text);
            }
            return text;
        } catch (Exception e) {
            log.warn("[VoiceService] Local Vosk STT fallback failed: {}", e.getMessage());
            return "";
        }
    }

    private void initAudioLine() throws LineUnavailableException {
        AudioFormat format = new AudioFormat(16000.0f, 16, 1, true, false);
        DataLine.Info info = new DataLine.Info(TargetDataLine.class, format);

        if (!AudioSystem.isLineSupported(info)) {
            throw new LineUnavailableException("TargetDataLine not supported for 16kHz 16-bit mono PCM.");
        }

        audioLine = (TargetDataLine) AudioSystem.getLine(info);
        audioLine.open(format, 16000 * 2); // 1-second internal buffer
        audioLine.start();
    }

    /**
     * STANDBY mode: Reads audio stream and matches for "Netra" or "Hey Netra" via
     * Vosk.
     */
    private void handleStandby(byte[] byteBuffer) {
        int bytesRead = audioLine.read(byteBuffer, 0, byteBuffer.length);
        if (bytesRead <= 0)
            return;

        // Smoothly track background room noise during standby
        if (bytesRead >= 2) {
            short[] shortBuffer = new short[bytesRead / 2];
            ByteBuffer.wrap(byteBuffer, 0, bytesRead).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shortBuffer);
            double rms = calculateRms(shortBuffer, shortBuffer.length);
            if (rms > 40 && rms < 2000) {
                rollingAmbientRms = rollingAmbientRms * 0.95 + rms * 0.05;
            }
        }

        boolean wakeTriggered = false;
        if (recognizer.acceptWaveForm(byteBuffer, bytesRead)) {
            String resultJson = recognizer.getResult();
            wakeTriggered = containsWakeWord(resultJson);
        } else {
            String partialJson = recognizer.getPartialResult();
            wakeTriggered = containsWakeWord(partialJson);
        }

        if (wakeTriggered) {
            log.info("[VoiceService] >>> Wake-word triggered via Vosk! <<<");
            recognizer.reset();
            currentState = VoiceState.RECORDING;
            statusCapsule.setState(FloatingStatusCapsule.CapsuleState.LISTENING);
        }
    }

    private boolean containsWakeWord(String json) {
        if (json == null || json.isBlank())
            return false;
        try {
            JsonNode root = objectMapper.readTree(json);
            String text = root.path("text").asText("");
            if (text.isEmpty()) {
                text = root.path("partial").asText("");
            }
            if (text.isBlank() || text.equals("[unk]"))
                return false;
            String lower = text.toLowerCase().trim();

            // Focused phonetic matching for "Netra" & Jarvis wake phrases (avoid generic English words)
            boolean matched = lower.contains("netra")
                    || lower.contains("nethra")
                    || lower.contains("nedra")
                    || lower.contains("hey netra")
                    || lower.contains("wake up netra")
                    || lower.contains("jarvis")
                    || lower.contains("nitro");

            if (matched) {
                log.info("[VoiceService] Wake word detected in audio: \"{}\"", text);
                return true;
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * RECORDING mode:
     * 1. Plays subtle chime and drains mic echo
     * 2. Captures speech until 1.5 seconds of RMS silence (after >=250ms speech)
     * 3. Sends audio buffer to Groq Whisper
     * 4. Queries LangChain4j NetraAssistant (Gemini 1.5 Flash + Tools)
     * 5. Synthesizes reply through laptop speakers
     * 6. Enters 5-second follow-up window
     */
    private void handleRecording() {
        byte[] preBuffer = pendingPreBuffer;
        pendingPreBuffer = null;

        ByteArrayOutputStream speechBaos = new ByteArrayOutputStream();
        byte[] byteBuffer = new byte[1024]; // ~32ms chunks
        short[] shortBuffer = new short[512];

        long silenceMs = 0;
        long speechMs = 0;
        long totalRecordingMs = 0;
        long chunkDurationMs = (512 * 1000L) / 16000L; // 32ms
        boolean speechDetected = false;
        int consecutiveSpeechChunks = 0;
        double speechThreshold = Math.max(silenceThreshold, rollingAmbientRms * 1.35);

        if (preBuffer != null && preBuffer.length > 0) {
            log.info("[VoiceService] Continuing hands-free follow-up capture seamlessly ({} bytes buffered)…",
                    preBuffer.length);
            speechBaos.writeBytes(preBuffer);
            speechDetected = true;
            speechMs = 250;
            consecutiveSpeechChunks = 2;
        } else {
            log.info("[VoiceService] Emitting wake chime and recording speech…");
            // Mute mic briefly while playing wake chime so speaker echo cannot leak into capture
            if (audioLine != null) {
                try {
                    audioLine.stop();
                    audioLine.flush();
                } catch (Exception ignored) {
                }
            }
            audioPlayerService.playChime();
            try {
                Thread.sleep(180);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (audioLine != null) {
                try {
                    audioLine.flush();
                    audioLine.start();
                } catch (Exception ignored) {
                }
            }
        }

        while (running.get() && currentState == VoiceState.RECORDING) {
            int bytesRead = audioLine.read(byteBuffer, 0, byteBuffer.length);
            if (bytesRead <= 0)
                continue;

            speechBaos.write(byteBuffer, 0, bytesRead);
            totalRecordingMs += chunkDurationMs;

            ByteBuffer.wrap(byteBuffer, 0, bytesRead).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shortBuffer, 0,
                    bytesRead / 2);
            double rms = calculateRms(shortBuffer, bytesRead / 2);

            if (rms > speechThreshold) {
                consecutiveSpeechChunks++;
                speechMs += chunkDurationMs;
                if (consecutiveSpeechChunks >= 4 && speechMs >= 250) {
                    silenceMs = 0;
                    speechDetected = true;
                }
            } else {
                consecutiveSpeechChunks = 0;
                if (speechDetected) {
                    silenceMs += chunkDurationMs;
                }
            }

            // Stop condition 1: User paused after speaking (responsive pause detection!)
            if (speechDetected && silenceMs >= silenceDurationMs) {
                log.info("[VoiceService] User paused ({} ms silence after {} ms speech). Stopping capture and executing immediately.",
                        silenceMs, speechMs);
                break;
            }

            // Stop condition 2: Max safety duration (20 seconds)
            if (totalRecordingMs >= 20000) {
                log.info("[VoiceService] Max recording duration reached (20s). Stopping capture.");
                break;
            }

            // Stop condition 3: User triggered wake-word but never spoke (4.5s timeout)
            if (!speechDetected && totalRecordingMs >= 4500) {
                log.info("[VoiceService] No speech detected after wake-word. Returning to standby.");
                currentState = VoiceState.STANDBY;
                statusCapsule.setState(FloatingStatusCapsule.CapsuleState.IDLE);
                return;
            }
        }

        byte[] pcmData = speechBaos.toByteArray();
        if (pcmData.length < 3200 || !speechDetected || speechMs < 300) {
            log.info("[VoiceService] Audio buffer insufficient (speechMs={}). Returning to standby.", speechMs);
            currentState = VoiceState.STANDBY;
            statusCapsule.setState(FloatingStatusCapsule.CapsuleState.IDLE);
            return;
        }

        // Processing & Execution (with lightweight System.nanoTime() turn breakdown)
        long turnStartNs = System.nanoTime();
        currentState = VoiceState.PROCESSING;
        statusCapsule.setState(FloatingStatusCapsule.CapsuleState.THINKING, "Understanding...");
        log.info("[VoiceService] Transcribing {} KB audio via Groq Whisper…", pcmData.length / 1024);
        long sttStartNs = System.nanoTime();
        String transcribedText = transcriptionService.transcribe(pcmData);
        if (transcriptionService.isAuthFailed()) {
            log.error("[VoiceService] Groq API key is invalid (HTTP 401/403). Notifying user instead of sending noisy local transcript.");
            currentState = VoiceState.SPEAKING;
            String msg = "Chief, my Groq speech key is invalid. Please update GROQ_API_KEY in your dot env file.";
            statusCapsule.setState(FloatingStatusCapsule.CapsuleState.SPEAKING, msg);
            speakWithMicMuted(msg);
            currentState = VoiceState.STANDBY;
            statusCapsule.setState(FloatingStatusCapsule.CapsuleState.IDLE);
            return;
        }
        if (transcribedText.isBlank() && !transcriptionService.isConfigured() && voskModel != null) {
            log.warn("[VoiceService] Groq Whisper not configured; falling back to local offline Vosk STT…");
            String localText = transcribeLocallyWithVosk(pcmData);
            if (localText.split("\\s+").length >= 2 || localText.length() >= 6) {
                transcribedText = localText;
            }
        }
        long sttMs = (System.nanoTime() - sttStartNs) / 1_000_000L;

        if (transcribedText.isBlank()) {
            log.warn("[VoiceService] Empty transcription ({} ms). Returning to standby.", sttMs);
            currentState = VoiceState.STANDBY;
            statusCapsule.setState(FloatingStatusCapsule.CapsuleState.IDLE);
            return;
        }

        log.info("[VoiceService] Transcribed in {} ms: \"{}\"", sttMs, transcribedText);

        // Check for direct voice control commands (Stop, Cancel, Sleep, Shutdown)
        if (handleDirectVoiceCommands(transcribedText)) {
            return;
        }

        // Fast greeting response: "Hey Netra" / "Hey Jarvis" immediately responds without waiting for LLM
        if (isGreetingCommand(transcribedText)) {
            log.info("[VoiceService] Direct wake greeting recognized ('{}'). Responding instantly.", transcribedText);
            currentState = VoiceState.SPEAKING;
            statusCapsule.setState(FloatingStatusCapsule.CapsuleState.SPEAKING, "Yes Chief, I'm listening.");
            long ttsStartNs = System.nanoTime();
            speakWithMicMuted("Yes Chief, I'm listening.");
            long ttsMs = (System.nanoTime() - ttsStartNs) / 1_000_000L;
            logTurnBreakdown(totalRecordingMs, sttMs, 0L, ttsMs, (System.nanoTime() - turnStartNs) / 1_000_000L);
            if (running.get() && currentState == VoiceState.SPEAKING) {
                currentState = VoiceState.FOLLOW_UP;
                statusCapsule.setState(FloatingStatusCapsule.CapsuleState.LISTENING);
            }
            return;
        }

        long llmMs = 0L;
        long ttsMs = 0L;
        try {
            statusCapsule.setState(FloatingStatusCapsule.CapsuleState.THINKING, "Thinking...");
            log.info("[VoiceService] Executing query via LangChain4j agent…");
            long llmStartNs = System.nanoTime();
            String reply = conversationService.ask(transcribedText);
            llmMs = (System.nanoTime() - llmStartNs) / 1_000_000L;
            log.info("[VoiceService] Agent reply ({} chars) in {} ms: \"{}\"", reply.length(), llmMs, reply);

            // Audio Playback (mic muted to prevent speaker echo)
            currentState = VoiceState.SPEAKING;
            statusCapsule.setState(FloatingStatusCapsule.CapsuleState.SPEAKING, reply);
            long ttsStartNs = System.nanoTime();
            speakWithMicMuted(reply);
            ttsMs = (System.nanoTime() - ttsStartNs) / 1_000_000L;

        } catch (Exception e) {
            log.error("[VoiceService] Error during agent execution: {}", e.getMessage(), e);
            currentState = VoiceState.SPEAKING;
            statusCapsule.setState(FloatingStatusCapsule.CapsuleState.SPEAKING, "Sorry, I encountered an error executing that request.");
            long ttsStartNs = System.nanoTime();
            speakWithMicMuted("Sorry, I encountered an error executing that request.");
            ttsMs = (System.nanoTime() - ttsStartNs) / 1_000_000L;
        }

        logTurnBreakdown(totalRecordingMs, sttMs, llmMs, ttsMs, (System.nanoTime() - turnStartNs) / 1_000_000L);

        // Enter follow-up window only if not interrupted/cancelled during playback
        if (running.get() && currentState == VoiceState.SPEAKING) {
            log.info("[VoiceService] Entering hands-free follow-up window ({} ms)…", followUpWindowMs);
            currentState = VoiceState.FOLLOW_UP;
            statusCapsule.setState(FloatingStatusCapsule.CapsuleState.LISTENING);
        }
    }

    /**
     * SLEEPING mode: Mic listens for wake-up keyword spotted by Vosk ("wake up",
     * "wake up netra", "hey netra").
     */
    private void handleSleeping(byte[] byteBuffer) {
        int bytesRead = audioLine.read(byteBuffer, 0, byteBuffer.length);
        if (bytesRead <= 0)
            return;

        boolean wakeTriggered = false;
        if (recognizer.acceptWaveForm(byteBuffer, bytesRead)) {
            String resultJson = recognizer.getResult();
            wakeTriggered = containsWakeUpWord(resultJson);
        } else {
            String partialJson = recognizer.getPartialResult();
            wakeTriggered = containsWakeUpWord(partialJson);
        }

        if (wakeTriggered) {
            log.info("[VoiceService] >>> Wake-up detected from sleep mode! <<<");
            recognizer.reset();
            audioPlayerService.playChime();
            statusCapsule.setState(FloatingStatusCapsule.CapsuleState.SPEAKING);
            speakWithMicMuted("I am awake and listening, Chief.");
            currentState = VoiceState.FOLLOW_UP;
            statusCapsule.setState(FloatingStatusCapsule.CapsuleState.LISTENING);
        }
    }

    private boolean containsWakeUpWord(String json) {
        if (json == null || json.isBlank())
            return false;
        try {
            JsonNode root = objectMapper.readTree(json);
            String text = root.path("text").asText("");
            if (text.isEmpty()) {
                text = root.path("partial").asText("");
            }
            if (text.isBlank() || text.equals("[unk]"))
                return false;
            String lower = text.toLowerCase().trim();
            return lower.contains("wake up")
                    || lower.contains("netra")
                    || lower.contains("nethra")
                    || lower.contains("nedra")
                    || lower.contains("jarvis")
                    || lower.contains("computer")
                    || lower.contains("assistant")
                    || lower.contains("nature")
                    || lower.contains("natural")
                    || lower.contains("neutral")
                    || lower.contains("nitro")
                    || lower.contains("metro");
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Intercepts direct system commands so they execute instantly without querying
     * the LLM.
     */
    private boolean handleDirectVoiceCommands(String transcribedText) {
        String clean = cleanCommandText(transcribedText);

        if (isStopCommand(clean)) {
            log.info("[VoiceService] Voice command: Cancel/Stop recognized ('{}'). Aborting.", transcribedText);
            audioPlayerService.stopSpeaking();
            audioPlayerService.playDismissChime();
            currentState = VoiceState.STANDBY;
            statusCapsule.setState(FloatingStatusCapsule.CapsuleState.IDLE);
            return true;
        }

        if (isSleepCommand(clean)) {
            log.info("[VoiceService] Voice command: Sleep recognized ('{}'). Entering SLEEPING mode.", transcribedText);
            statusCapsule.setState(FloatingStatusCapsule.CapsuleState.SLEEPING);
            speakWithMicMuted("Going to sleep. Say 'Wake up' or 'Hey Jarvis' when you need me.");
            currentState = VoiceState.SLEEPING;
            // Allow brief delay then return capsule to subtle standby
            Thread.ofVirtual().start(() -> {
                try {
                    Thread.sleep(2000);
                } catch (InterruptedException ignored) {
                }
                if (currentState == VoiceState.SLEEPING) {
                    statusCapsule.setState(FloatingStatusCapsule.CapsuleState.IDLE);
                }
            });
            return true;
        }

        if (isShutdownCommand(clean)) {
            log.info("[VoiceService] Voice command: Shutdown recognized ('{}'). Stopping NETRA.", transcribedText);
            statusCapsule.setState(FloatingStatusCapsule.CapsuleState.IDLE);
            speakWithMicMuted("Shutting down NETRA. Goodbye, Chief.");
            running.set(false);
            Thread.ofVirtual().start(() -> {
                try {
                    Thread.sleep(2500);
                } catch (InterruptedException ignored) {
                }
                System.exit(0);
            });
            return true;
        }

        return false;
    }

    private String cleanCommandText(String text) {
        if (text == null)
            return "";
        String clean = text.toLowerCase().replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+", " ").trim();
        clean = clean.replaceFirst("^(hey\\s+)?(netra|nethra|jarvis|computer|assistant)\\s+", "");
        clean = clean.replaceFirst("^please\\s+", "");
        return clean.trim();
    }

    private boolean isGreetingCommand(String transcribedText) {
        if (transcribedText == null) return false;
        String raw = transcribedText.toLowerCase().replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+", " ").trim();
        return raw.equals("hey netra")
                || raw.equals("netra")
                || raw.equals("hi netra")
                || raw.equals("hello netra")
                || raw.equals("hey jarvis")
                || raw.equals("jarvis")
                || raw.equals("wake up")
                || raw.equals("wake up netra")
                || raw.equals("hey computer")
                || raw.equals("computer")
                || raw.equals("hey")
                || raw.equals("hello")
                || raw.equals("hi")
                || raw.equals("are you there")
                || raw.equals("you there");
    }

    private boolean isStopCommand(String clean) {
        return clean.equals("stop")
                || clean.equals("cancel")
                || clean.equals("never mind")
                || clean.equals("nevermind")
                || clean.equals("abort")
                || clean.equals("dismiss")
                || clean.equals("forget it")
                || clean.equals("stop it")
                || clean.equals("be quiet")
                || clean.equals("quiet")
                || clean.equals("silence");
    }

    private boolean isSleepCommand(String clean) {
        return clean.contains("go to sleep")
                || clean.equals("sleep")
                || clean.contains("stop listening")
                || clean.contains("pause listening")
                || clean.contains("take a break")
                || clean.contains("stand down")
                || clean.equals("goodbye")
                || clean.equals("good bye")
                || clean.equals("bye")
                || clean.equals("mute");
    }

    private boolean isShutdownCommand(String clean) {
        return clean.contains("shut down")
                || clean.contains("shutdown")
                || clean.equals("exit")
                || clean.equals("quit")
                || clean.contains("turn off netra")
                || clean.contains("turn yourself off")
                || clean.contains("close netra")
                || clean.contains("power off");
    }

    // ── Public manual control endpoints ────────────────────────────────────

    public void requestCancel() {
        log.info("[VoiceService] Manual cancel requested.");
        pendingPreBuffer = null;
        audioPlayerService.stopSpeaking();
        audioPlayerService.playDismissChime();
        if (recognizer != null) {
            recognizer.reset();
        }
        if (currentState != VoiceState.SLEEPING) {
            currentState = VoiceState.STANDBY;
        }
        statusCapsule.setState(FloatingStatusCapsule.CapsuleState.IDLE);
    }

    public void requestSleep() {
        log.info("[VoiceService] Manual sleep requested.");
        pendingPreBuffer = null;
        audioPlayerService.stopSpeaking();
        currentState = VoiceState.SLEEPING;
        statusCapsule.setState(FloatingStatusCapsule.CapsuleState.SLEEPING);
        Thread.ofVirtual().start(() -> {
            try {
                Thread.sleep(2000);
            } catch (InterruptedException ignored) {
            }
            if (currentState == VoiceState.SLEEPING) {
                statusCapsule.setState(FloatingStatusCapsule.CapsuleState.IDLE);
            }
        });
    }

    public void requestWakeUp() {
        log.info("[VoiceService] Manual wake up requested.");
        pendingPreBuffer = null;
        if (recognizer != null) {
            recognizer.reset();
        }
        audioPlayerService.playChime();
        currentState = VoiceState.FOLLOW_UP;
        statusCapsule.setState(FloatingStatusCapsule.CapsuleState.LISTENING);
    }

    public String getCurrentState() {
        return currentState.name();
    }

    /**
     * Pauses microphone capture while TTS speaks through speakers to eliminate
     * acoustic self-echo, then waits briefly for room acoustics to settle and flushes.
     */
    private void speakWithMicMuted(String text) {
        if (audioLine != null) {
            try {
                audioLine.stop();
                audioLine.flush();
            } catch (Exception e) {
                log.debug("[VoiceService] Could not pause audioLine before TTS: {}", e.getMessage());
            }
        }
        try {
            audioPlayerService.speak(text);
        } finally {
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (audioLine != null) {
                try {
                    audioLine.flush();
                    audioLine.start();
                } catch (Exception e) {
                    log.debug("[VoiceService] Could not resume audioLine after TTS: {}", e.getMessage());
                }
            }
        }
    }

    /**
     * FOLLOW_UP mode:
     * Keeps mic listening hands-free. Uses a rolling pre-buffer so the start of the
     * user's next command is never clipped when transitioning into RECORDING.
     */
    private void handleFollowUp(byte[] byteBuffer) throws Exception {
        audioLine.flush();

        long followUpStart = System.currentTimeMillis();
        short[] shortBuffer = new short[byteBuffer.length / 2];
        long chunkDurationMs = (shortBuffer.length * 1000L) / 16000L;
        long speechMs = 0;
        double followUpSpeechThreshold = Math.max(silenceThreshold, rollingAmbientRms * 1.45);

        java.util.ArrayDeque<byte[]> preBufferQueue = new java.util.ArrayDeque<>(8);

        while (running.get() && currentState == VoiceState.FOLLOW_UP) {
            long elapsed = System.currentTimeMillis() - followUpStart;
            if (elapsed >= followUpWindowMs) {
                log.info("[VoiceService] Follow-up window ({} ms) expired without speech. Returning to standby.",
                        followUpWindowMs);
                recognizer.reset();
                currentState = VoiceState.STANDBY;
                statusCapsule.setState(FloatingStatusCapsule.CapsuleState.IDLE);
                return;
            }

            int bytesRead = audioLine.read(byteBuffer, 0, byteBuffer.length);
            if (bytesRead > 0) {
                byte[] copy = new byte[bytesRead];
                System.arraycopy(byteBuffer, 0, copy, 0, bytesRead);
                if (preBufferQueue.size() >= 6) {
                    preBufferQueue.pollFirst();
                }
                preBufferQueue.addLast(copy);

                ByteBuffer.wrap(byteBuffer, 0, bytesRead).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                        .get(shortBuffer, 0, bytesRead / 2);
                double rms = calculateRms(shortBuffer, bytesRead / 2);

                if (rms > followUpSpeechThreshold) {
                    speechMs += chunkDurationMs;
                    if (speechMs >= 190) {
                        log.info("[VoiceService] Follow-up speech detected! Continuing hands-free conversation.");
                        ByteArrayOutputStream preBaos = new ByteArrayOutputStream();
                        for (byte[] chunk : preBufferQueue) {
                            preBaos.writeBytes(chunk);
                        }
                        pendingPreBuffer = preBaos.toByteArray();
                        currentState = VoiceState.RECORDING;
                        statusCapsule.setState(FloatingStatusCapsule.CapsuleState.LISTENING);
                        return;
                    }
                } else {
                    speechMs = Math.max(0, speechMs - chunkDurationMs);
                }
            }
        }
    }

    private void logTurnBreakdown(long captureMs, long sttMs, long llmMs, long ttsMs, long postCaptureTotalMs) {
        long denom = Math.max(1L, postCaptureTotalMs);
        log.info(String.format(
                """
                [Latency] Voice Turn Breakdown:
                  Phase                  | Duration (ms) | %% of Processing
                  -----------------------+---------------+----------------
                  Capture / VAD          | %13d | (pre-processing)
                  STT (Groq Whisper)     | %13d | %13.1f%%
                  LLM + Tool Execution   | %13d | %13.1f%%
                  TTS (Speech Playback)  | %13d | %13.1f%%
                  Total (post-capture)   | %13d |         100.0%%
                """,
                captureMs,
                sttMs, (sttMs * 100.0) / denom,
                llmMs, (llmMs * 100.0) / denom,
                ttsMs, (ttsMs * 100.0) / denom,
                postCaptureTotalMs
        ));
    }

    private double calculateRms(short[] samples, int count) {
        if (count <= 0)
            return 0.0;
        double sum = 0.0;
        for (int i = 0; i < count; i++) {
            sum += (double) samples[i] * samples[i];
        }
        return Math.sqrt(sum / count);
    }
}
