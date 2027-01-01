package com.netra.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;

/**
 * GroqTranscriptionService — Fast speech-to-text via Groq's Whisper API endpoint.
 *
 * Encodes recorded PCM audio into standard 16kHz WAV format and sends it via
 * Java 21's HttpClient as multipart/form-data.
 */
@Service
public class GroqTranscriptionService {

    private static final Logger log = LoggerFactory.getLogger(GroqTranscriptionService.class);
    private static final String GROQ_WHISPER_URL = "https://api.groq.com/openai/v1/audio/transcriptions";

    private final String groqApiKey;
    private final String modelName;
    private volatile HttpClient httpClient;
    private volatile boolean authFailed = false;
    private final ObjectMapper objectMapper;

    public GroqTranscriptionService(
            @Value("${netra.groq.api-key:}") String groqApiKey,
            @Value("${netra.groq.model:whisper-large-v3}") String modelName) {
        this.groqApiKey = groqApiKey == null ? "" : groqApiKey.trim();
        this.modelName = modelName;
        // httpClient is lazy-initialized on first transcription call (avoids loopback failure at startup)
        this.objectMapper = new ObjectMapper();
    }

    @PostConstruct
    public void warmUpClient() {
        if (!isConfigured()) {
            return;
        }
        Thread.ofVirtual()
                .name("netra-groq-warmup")
                .start(this::httpClient);
    }

    /** Lazy-initializes HttpClient with HTTP/2 support for low-latency multiplexed requests. */
    private HttpClient httpClient() {
        if (httpClient == null) {
            synchronized (this) {
                if (httpClient == null) {
                    httpClient = HttpClient.newBuilder()
                            .connectTimeout(Duration.ofSeconds(15))
                            .build();
                }
            }
        }
        return httpClient;
    }

    public boolean isConfigured() {
        return !groqApiKey.isEmpty() && !groqApiKey.equalsIgnoreCase("YOUR_GROQ_API_KEY_HERE");
    }

    public boolean isAuthFailed() {
        return authFailed;
    }

    /**
     * Transcribes 16kHz, 16-bit mono PCM audio buffer using Groq Whisper.
     *
     * @param pcmBytes Raw audio samples
     * @return Transcribed text, or empty string on failure
     */
    public String transcribe(byte[] pcmBytes) {
        if (!isConfigured()) {
            log.warn("[GroqSTT] Groq API key is not configured. Set netra.groq.api-key or GROQ_API_KEY environment variable.");
            return "";
        }

        if (pcmBytes == null || pcmBytes.length < 3200) { // < 100ms
            log.debug("[GroqSTT] Audio buffer too short for transcription.");
            return "";
        }

        try {
            byte[] wavBytes = pcmToWav(pcmBytes, 16000, (short) 1, (short) 16);
            return sendToGroq(wavBytes, "audio.wav", "audio/wav");
        } catch (Exception e) {
            log.error("[GroqSTT] Transcription error: {}", e.getMessage(), e);
            return "";
        }
    }

    /**
     * Transcribes an uploaded audio file (WAV, M4A, MP3, WebM, etc.) through Groq Whisper.
     * Used by the mobile app's /api/transcribe endpoint so the phone never needs a Groq key.
     *
     * @param audioBytes    Raw uploaded audio file bytes
     * @param filename      Original filename (used to infer format)
     * @param contentType   MIME type of the upload
     * @return Transcribed text (empty string on failure or unusable audio)
     */
    public String transcribeAudioFile(byte[] audioBytes, String filename, String contentType) {
        if (!isConfigured()) {
            log.warn("[GroqSTT] Groq API key is not configured. Set netra.groq.api-key or GROQ_API_KEY environment variable.");
            return "";
        }
        if (audioBytes == null || audioBytes.length < 100) {
            log.debug("[GroqSTT] Uploaded audio file too short for transcription.");
            return "";
        }
        try {
            String safeName = (filename == null || filename.isBlank()) ? "audio.wav" : filename.replaceAll("[^a-zA-Z0-9._-]", "_");
            String safeType = (contentType == null || contentType.isBlank() || contentType.equals("application/octet-stream"))
                    ? guessContentType(safeName)
                    : contentType;
            return sendToGroq(audioBytes, safeName, safeType);
        } catch (Exception e) {
            log.error("[GroqSTT] File transcription error: {}", e.getMessage(), e);
            return "";
        }
    }

    private String guessContentType(String filename) {
        String lower = filename.toLowerCase();
        if (lower.endsWith(".m4a") || lower.endsWith(".mp4")) return "audio/mp4";
        if (lower.endsWith(".mp3")) return "audio/mpeg";
        if (lower.endsWith(".webm")) return "audio/webm";
        if (lower.endsWith(".ogg")) return "audio/ogg";
        return "audio/wav";
    }

    private String sendToGroq(byte[] audioBytes, String filename, String contentType) throws Exception {
        log.info("[GroqSTT] Sending {} KB {} audio to Groq Whisper ({})…",
                audioBytes.length / 1024, contentType, modelName);

        String boundary = "----NetraBoundary" + UUID.randomUUID().toString().replace("-", "");
        byte[] multipartBody = buildMultipartFormData(boundary, audioBytes, filename, contentType);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(GROQ_WHISPER_URL))
                .header("Authorization", "Bearer " + groqApiKey)
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .timeout(Duration.ofSeconds(25))
                .POST(HttpRequest.BodyPublishers.ofByteArray(multipartBody))
                .build();

        HttpResponse<String> response = httpClient().send(request, HttpResponse.BodyHandlers.ofString());

        if (response.statusCode() == 200) {
            authFailed = false;
            JsonNode root = objectMapper.readTree(response.body());
            String transcription = root.path("text").asText("").trim();
            log.info("[GroqSTT] Transcription result: \"{}\"", transcription);

            if (isHallucination(transcription)) {
                log.warn("[GroqSTT] Discarded hallucinated or unusable transcription: \"{}\"", transcription);
                return "";
            }
            return transcription;
        } else {
            if (response.statusCode() == 401 || response.statusCode() == 403) {
                authFailed = true;
            }
            log.error("[GroqSTT] Groq Whisper API returned HTTP {}: {}", response.statusCode(), response.body());
            return "";
        }
    }

    private boolean isHallucination(String text) {
        if (text == null || text.isBlank()) return true;
        String cleaned = text.trim();
        String lower = cleaned.toLowerCase().replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+", " ").trim();
        if (lower.isEmpty()) return true;

        // Common Whisper hallucinations on low energy / silence / prompt bleed
        if (lower.equals("c est parti")
                || lower.equals("merci")
                || lower.equals("merci d avoir regarde cette video")
                || lower.equals("merci d avoir regarde")
                || lower.equals("sous titres realises par")
                || lower.equals("sous titres realises para")
                || lower.equals("thank you for watching")
                || lower.equals("thanks for watching")
                || lower.equals("please subscribe")
                || lower.equals("subscribe")
                || lower.equals("amara org")
                || lower.equals("the end")
                || lower.equals("bye")
                || lower.equals("netra c est parti")
                || lower.equals("terminal files and files")
                || lower.equals("hey netra open chrome search the web launch spotify play youtube")) {
            return true;
        }

        if (lower.contains("merci d avoir") || lower.contains("sous titres") || lower.contains("amara org")
                || lower.contains("thank you for watching") || lower.contains("please subscribe")) {
            return true;
        }

        // Reject obvious non-English outputs when English is expected
        int letters = 0;
        int nonAscii = 0;
        for (int i = 0; i < cleaned.length(); i++) {
            char c = cleaned.charAt(i);
            if (Character.isLetter(c)) letters++;
            if (c > 127) nonAscii++;
        }
        if (letters > 0 && nonAscii > Math.max(2, letters / 3)) {
            return true;
        }

        return false;
    }

    /**
     * Constructs a multipart/form-data payload with the audio file and model parameters.
     */
    private byte[] buildMultipartFormData(String boundary, byte[] audioBytes, String filename, String contentType) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        String lineBreak = "\r\n";

        // Field: model
        baos.write(("--" + boundary + lineBreak).getBytes(StandardCharsets.UTF_8));
        baos.write(("Content-Disposition: form-data; name=\"model\"" + lineBreak + lineBreak).getBytes(StandardCharsets.UTF_8));
        baos.write((modelName + lineBreak).getBytes(StandardCharsets.UTF_8));

        // Field: language (lock to English to prevent foreign language hallucinations)
        baos.write(("--" + boundary + lineBreak).getBytes(StandardCharsets.UTF_8));
        baos.write(("Content-Disposition: form-data; name=\"language\"" + lineBreak + lineBreak).getBytes(StandardCharsets.UTF_8));
        baos.write(("en" + lineBreak).getBytes(StandardCharsets.UTF_8));

        // Field: prompt (guides Whisper towards correct vocabulary recognition)
        baos.write(("--" + boundary + lineBreak).getBytes(StandardCharsets.UTF_8));
        baos.write(("Content-Disposition: form-data; name=\"prompt\"" + lineBreak + lineBreak).getBytes(StandardCharsets.UTF_8));
        baos.write(("Hey Netra, open Chrome, search the web, launch Spotify, play YouTube." + lineBreak).getBytes(StandardCharsets.UTF_8));

        // Field: temperature (0.0 for deterministic transcription)
        baos.write(("--" + boundary + lineBreak).getBytes(StandardCharsets.UTF_8));
        baos.write(("Content-Disposition: form-data; name=\"temperature\"" + lineBreak + lineBreak).getBytes(StandardCharsets.UTF_8));
        baos.write(("0.0" + lineBreak).getBytes(StandardCharsets.UTF_8));

        // Field: file
        baos.write(("--" + boundary + lineBreak).getBytes(StandardCharsets.UTF_8));
        baos.write(("Content-Disposition: form-data; name=\"file\"; filename=\"" + filename + "\"" + lineBreak).getBytes(StandardCharsets.UTF_8));
        baos.write(("Content-Type: " + contentType + lineBreak + lineBreak).getBytes(StandardCharsets.UTF_8));
        baos.write(audioBytes);
        baos.write(lineBreak.getBytes(StandardCharsets.UTF_8));

        // End boundary
        baos.write(("--" + boundary + "--" + lineBreak).getBytes(StandardCharsets.UTF_8));

        return baos.toByteArray();
    }

    /**
     * Converts raw PCM samples to a valid RIFF/WAVE byte buffer.
     */
    private byte[] pcmToWav(byte[] pcmData, int sampleRate, short channels, short bitsPerSample) {
        int byteRate = sampleRate * channels * (bitsPerSample / 8);
        short blockAlign = (short) (channels * (bitsPerSample / 8));
        int dataLength = pcmData.length;
        int totalLength = 36 + dataLength;

        ByteBuffer buffer = ByteBuffer.allocate(44 + dataLength);
        buffer.order(ByteOrder.LITTLE_ENDIAN);

        // RIFF header
        buffer.put(new byte[]{'R', 'I', 'F', 'F'});
        buffer.putInt(totalLength);
        buffer.put(new byte[]{'W', 'A', 'V', 'E'});

        // fmt chunk
        buffer.put(new byte[]{'f', 'm', 't', ' '});
        buffer.putInt(16); // Subchunk1Size for PCM
        buffer.putShort((short) 1); // AudioFormat: 1 = PCM
        buffer.putShort(channels);
        buffer.putInt(sampleRate);
        buffer.putInt(byteRate);
        buffer.putShort(blockAlign);
        buffer.putShort(bitsPerSample);

        // data chunk
        buffer.put(new byte[]{'d', 'a', 't', 'a'});
        buffer.putInt(dataLength);
        buffer.put(pcmData);

        return buffer.array();
    }
}
