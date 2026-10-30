package com.netra.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.atomic.AtomicBoolean;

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
    private final NetraAssistant netraAssistant;
    private final FloatingStatusCapsule statusCapsule;
    private final ObjectMapper objectMapper;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile VoiceState currentState = VoiceState.STANDBY;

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
            NetraAssistant netraAssistant,
            FloatingStatusCapsule statusCapsule) {
        this.voiceEnabled = voiceEnabled;
        this.modelPath = modelPath;
        this.silenceThreshold = silenceThreshold;
        this.silenceDurationMs = silenceDurationMs;
        this.followUpWindowMs = followUpWindowMs;
        this.transcriptionService = transcriptionService;
        this.audioPlayerService = audioPlayerService;
        this.netraAssistant = netraAssistant;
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

    private void runVoicePipeline() {
        log.info("[VoiceService] Initializing Always-Listening Vosk Pipeline on Java 21 Virtual Thread…");

        File modelDir = new File(modelPath);
        if (!modelDir.exists() || !modelDir.isDirectory()) {
            log.warn("[VoiceService] Vosk model directory not found at '{}'. Voice wake-word is standby.",
                    modelDir.getAbsolutePath());
            return;
        }

        try {
            initVosk();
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
            "[\"netra\", \"hey netra\", \"wake up\", \"wake up netra\", \"nature\", \"hey nature\", \"neutral\", \"hey neutral\", \"nitro\", \"hey nitro\", \"metro\", \"hey metro\", \"jarvis\", \"hey jarvis\", \"listen\", \"hey\", \"[unk]\"]";

    private void initVosk() throws Exception {
        LibVosk.setLogLevel(LogLevel.WARNINGS);
        log.info("[VoiceService] Loading Vosk acoustic model from: {}", new File(modelPath).getAbsolutePath());
        this.voskModel = new Model(modelPath);
        // Constrain recognizer with wake-word grammar so Vosk directly maps speech phonemes to "netra" / "hey netra"
        this.recognizer = new Recognizer(voskModel, 16000.0f, WAKE_GRAMMAR);
        log.info("[VoiceService] Vosk acoustic model loaded with custom wake-word grammar successfully.");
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

            // Broad phonetic matching for "Netra" & common wake phrases
            boolean matched = lower.contains("netra")
                    || lower.contains("nethra")
                    || lower.contains("nedra")
                    || lower.contains("hey netra")
                    || lower.contains("wake up")
                    || lower.contains("jarvis")
                    || lower.contains("metro")
                    || lower.contains("nitro")
                    || lower.contains("extra")
                    || lower.contains("nature")
                    || lower.contains("natural")
                    || lower.contains("neutral")
                    || lower.contains("nectar")
                    || lower.contains("tetra");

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
     * 1. Plays subtle chime
     * 2. Captures speech until 1.5 seconds of RMS silence
     * 3. Sends audio buffer to Groq Whisper
     * 4. Queries LangChain4j NetraAssistant (Gemini 1.5 Flash + Tools)
     * 5. Synthesizes reply through laptop speakers
     * 6. Enters 5-second follow-up window
     */
    private void handleRecording() {
        log.info("[VoiceService] Emitting wake chime and recording speech…");
        audioPlayerService.playChime();

        audioLine.flush();

        ByteArrayOutputStream speechBaos = new ByteArrayOutputStream();
        byte[] byteBuffer = new byte[1024]; // ~32ms chunks
        short[] shortBuffer = new short[512];

        long silenceMs = 0;
        long totalRecordingMs = 0;
        long chunkDurationMs = (512 * 1000L) / 16000L; // 32ms
        boolean speechDetected = false;
        double ambientRms = 0;
        int calibrationFrames = 0;
        double speechThreshold = silenceThreshold;
        double silenceFloor = silenceThreshold * 0.85;

        while (running.get() && currentState == VoiceState.RECORDING) {
            int bytesRead = audioLine.read(byteBuffer, 0, byteBuffer.length);
            if (bytesRead <= 0)
                continue;

            speechBaos.write(byteBuffer, 0, bytesRead);
            totalRecordingMs += chunkDurationMs;

            ByteBuffer.wrap(byteBuffer, 0, bytesRead).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shortBuffer, 0,
                    bytesRead / 2);
            double rms = calculateRms(shortBuffer, bytesRead / 2);

            // Calibrate room ambient noise floor over first ~200ms
            if (calibrationFrames < 6) {
                ambientRms = Math.max(ambientRms, rms);
                calibrationFrames++;
                if (calibrationFrames == 6) {
                    speechThreshold = Math.max(silenceThreshold, ambientRms * 1.30);
                    silenceFloor = Math.max(silenceThreshold * 0.75, ambientRms * 1.12);
                    log.debug("[VoiceService] Ambient floor: {:.0f}, speechThreshold: {:.0f}, silenceFloor: {:.0f}",
                            ambientRms, speechThreshold, silenceFloor);
                }
            }

            if (rms > speechThreshold) {
                silenceMs = 0;
                speechDetected = true;
            } else if (speechDetected && rms < silenceFloor) {
                silenceMs += chunkDurationMs;
            }

            // Stop condition 1: 1.5 seconds of silence after user spoke
            if (speechDetected && silenceMs >= silenceDurationMs) {
                log.info("[VoiceService] Silence detected ({} ms). Stopping speech capture.", silenceMs);
                break;
            }

            // Stop condition 2: Max safety duration (20 seconds)
            if (totalRecordingMs >= 20000) {
                log.info("[VoiceService] Max recording duration reached (20s). Stopping capture.");
                break;
            }

            // Stop condition 3: User triggered wake-word but never spoke (5s timeout)
            if (!speechDetected && totalRecordingMs >= 5000) {
                log.info("[VoiceService] No speech detected after wake-word. Returning to standby.");
                currentState = VoiceState.STANDBY;
                statusCapsule.setState(FloatingStatusCapsule.CapsuleState.IDLE);
                return;
            }
        }

        byte[] pcmData = speechBaos.toByteArray();
        if (pcmData.length < 3200 || !speechDetected) {
            log.info("[VoiceService] Audio buffer insufficient. Returning to standby.");
            currentState = VoiceState.STANDBY;
            statusCapsule.setState(FloatingStatusCapsule.CapsuleState.IDLE);
            return;
        }

        // Processing & Execution
        currentState = VoiceState.PROCESSING;
        statusCapsule.setState(FloatingStatusCapsule.CapsuleState.THINKING);
        log.info("[VoiceService] Transcribing {} KB audio via Groq Whisper…", pcmData.length / 1024);
        String transcribedText = transcriptionService.transcribe(pcmData);

        if (transcribedText.isBlank()) {
            log.warn("[VoiceService] Empty transcription. Returning to standby.");
            currentState = VoiceState.STANDBY;
            statusCapsule.setState(FloatingStatusCapsule.CapsuleState.IDLE);
            return;
        }

        log.info("[VoiceService] Transcribed: \"{}\"", transcribedText);

        // Check for direct voice control commands (Stop, Cancel, Sleep, Shutdown)
        if (handleDirectVoiceCommands(transcribedText)) {
            return;
        }

        try {
            log.info("[VoiceService] Executing query via LangChain4j agent…");
            String reply = netraAssistant.chat(transcribedText);
            log.info("[VoiceService] Agent reply ({} chars): \"{}\"", reply.length(), reply);

            // Audio Playback
            currentState = VoiceState.SPEAKING;
            statusCapsule.setState(FloatingStatusCapsule.CapsuleState.SPEAKING);
            audioPlayerService.speak(reply);

        } catch (Exception e) {
            log.error("[VoiceService] Error during agent execution: {}", e.getMessage(), e);
            statusCapsule.setState(FloatingStatusCapsule.CapsuleState.SPEAKING);
            audioPlayerService.speak("Sorry, I encountered an error executing that request.");
        }

        // Enter follow-up window
        log.info("[VoiceService] Entering 5-second follow-up window…");
        currentState = VoiceState.FOLLOW_UP;
        statusCapsule.setState(FloatingStatusCapsule.CapsuleState.LISTENING);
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
            audioPlayerService.speak("I am awake and listening, Chief.");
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
            audioPlayerService.speak("Going to sleep. Say 'Hey Netra' or 'Wake up' when you need me.");
            currentState = VoiceState.SLEEPING;
            // Allow brief delay then fade to idle in sleeping mode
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
            audioPlayerService.speak("Shutting down NETRA. Goodbye, Chief.");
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
        clean = clean.replaceFirst("^(hey\\s+)?(netra|nethra)\\s+", "");
        clean = clean.replaceFirst("^please\\s+", "");
        return clean.trim();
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
        audioPlayerService.stopSpeaking();
        audioPlayerService.playDismissChime();
        if (currentState != VoiceState.SLEEPING) {
            currentState = VoiceState.STANDBY;
        }
        statusCapsule.setState(FloatingStatusCapsule.CapsuleState.IDLE);
    }

    public void requestSleep() {
        log.info("[VoiceService] Manual sleep requested.");
        audioPlayerService.stopSpeaking();
        currentState = VoiceState.SLEEPING;
        statusCapsule.setState(FloatingStatusCapsule.CapsuleState.SLEEPING);
    }

    public void requestWakeUp() {
        log.info("[VoiceService] Manual wake up requested.");
        audioPlayerService.playChime();
        currentState = VoiceState.STANDBY;
        statusCapsule.setState(FloatingStatusCapsule.CapsuleState.LISTENING);
    }

    public String getCurrentState() {
        return currentState.name();
    }

    /**
     * FOLLOW_UP mode:
     * Keeps mic listening for 5 seconds. If speech is detected, jumps directly back
     * to RECORDING.
     * If 5 seconds pass with silence, returns to STANDBY mode.
     */
    private void handleFollowUp(byte[] byteBuffer) throws Exception {
        audioLine.flush();
        long followUpStart = System.currentTimeMillis();
        short[] shortBuffer = new short[byteBuffer.length / 2];
        long chunkDurationMs = (shortBuffer.length * 1000L) / 16000L;
        int activeSpeechFrames = 0;

        while (running.get() && currentState == VoiceState.FOLLOW_UP) {
            long elapsed = System.currentTimeMillis() - followUpStart;
            if (elapsed >= followUpWindowMs) {
                log.info("[VoiceService] 5-second follow-up window expired without speech. Returning to standby.");
                recognizer.reset();
                currentState = VoiceState.STANDBY;
                statusCapsule.setState(FloatingStatusCapsule.CapsuleState.IDLE);
                return;
            }

            int bytesRead = audioLine.read(byteBuffer, 0, byteBuffer.length);
            if (bytesRead > 0) {
                ByteBuffer.wrap(byteBuffer, 0, bytesRead).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                        .get(shortBuffer, 0, bytesRead / 2);
                double rms = calculateRms(shortBuffer, bytesRead / 2);

                if (rms > silenceThreshold) {
                    activeSpeechFrames++;
                    if (activeSpeechFrames * chunkDurationMs >= 150) {
                        log.info(
                                "[VoiceService] Follow-up speech detected! Continuing conversation without wake-word.");
                        currentState = VoiceState.RECORDING;
                        statusCapsule.setState(FloatingStatusCapsule.CapsuleState.LISTENING);
                        return;
                    }
                } else {
                    activeSpeechFrames = Math.max(0, activeSpeechFrames - 1);
                }
            }

            Thread.sleep(10);
        }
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
