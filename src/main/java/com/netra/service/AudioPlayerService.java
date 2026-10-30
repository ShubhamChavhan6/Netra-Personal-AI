package com.netra.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * AudioPlayerService — Handles subtle audio notifications and text-to-speech output.
 *
 * Chime: Synthesized mathematically in RAM using smooth sine waves. Zero disk I/O.
 * Speech: Synthesizes responses via the native Windows SpeechSynthesizer (SAPI)
 * directly through laptop speakers.
 */
@Service
public class AudioPlayerService {

    private static final Logger log = LoggerFactory.getLogger(AudioPlayerService.class);

    @Value("${netra.tts.enabled:true}")
    private boolean ttsEnabled;

    @Value("${netra.tts.voice-name:Microsoft Zira Desktop}")
    private String voiceName;

    @Value("${netra.tts.rate:2}")
    private int speechRate;

    private final java.util.concurrent.atomic.AtomicReference<Process> activeSpeechProcess = new java.util.concurrent.atomic.AtomicReference<>();

    /**
     * Emits a pleasant, modern dual-frequency wake chime (Zero external audio files).
     */
    public void playChime() {
        playTwoTone(587.33, 880.00, 90, 140);
    }

    /**
     * Emits a soft descending dismiss chime when cancelling, stopping, or going to sleep.
     */
    public void playDismissChime() {
        playTwoTone(784.00, 392.00, 80, 130);
    }

    private void playTwoTone(double freq1, double freq2, int duration1Ms, int duration2Ms) {
        try {
            int sampleRate = 44100;
            int length1 = (int) (sampleRate * (duration1Ms / 1000.0));
            int length2 = (int) (sampleRate * (duration2Ms / 1000.0));
            byte[] audioData = new byte[(length1 + length2) * 2];

            int idx = 0;
            for (int i = 0; i < length1; i++) {
                double t = (double) i / sampleRate;
                double envelope = Math.sin(Math.PI * i / length1);
                short sample = (short) (Math.sin(2 * Math.PI * freq1 * t) * envelope * 12000);
                audioData[idx++] = (byte) (sample & 0xFF);
                audioData[idx++] = (byte) ((sample >> 8) & 0xFF);
            }

            for (int i = 0; i < length2; i++) {
                double t = (double) i / sampleRate;
                double envelope = Math.pow(1.0 - ((double) i / length2), 1.5);
                short sample = (short) (Math.sin(2 * Math.PI * freq2 * t) * envelope * 14000);
                audioData[idx++] = (byte) (sample & 0xFF);
                audioData[idx++] = (byte) ((sample >> 8) & 0xFF);
            }

            AudioFormat format = new AudioFormat(sampleRate, 16, 1, true, false);
            try (SourceDataLine line = AudioSystem.getSourceDataLine(format)) {
                line.open(format);
                line.start();
                line.write(audioData, 0, audioData.length);
                line.drain();
            }
        } catch (Exception e) {
            log.warn("[AudioPlayer] Could not play tone: {}", e.getMessage());
        }
    }

    /**
     * Stops any ongoing Windows TTS speech playback immediately.
     */
    public void stopSpeaking() {
        Process proc = activeSpeechProcess.getAndSet(null);
        if (proc != null && proc.isAlive()) {
            log.info("[TTS] Interrupting active speech playback.");
            proc.destroyForcibly();
        }
    }

    /**
     * Speaks the assistant's reply through laptop speakers using native Windows TTS.
     * Blocks until playback completes so the follow-up window starts precisely after speech ends.
     * Can be interrupted via stopSpeaking().
     *
     * @param rawText Text reply from the LLM (may contain markdown).
     */
    public void speak(String rawText) {
        if (!ttsEnabled || rawText == null || rawText.isBlank()) {
            return;
        }

        String spokenText = cleanMarkdownForSpeech(rawText);
        if (spokenText.isBlank()) {
            return;
        }

        log.info("[TTS] Speaking reply ({} characters)…", spokenText.length());

        try {
            // Write clean speech script to a temporary PowerShell script file to avoid escaping issues
            Path tempScript = Files.createTempFile("netra_tts_", ".ps1");
            try {
                // Escape single quotes for PowerShell literal
                String escapedText = spokenText.replace("'", "''");
                String script = """
                    Add-Type -AssemblyName System.Speech
                    $synth = New-Object System.Speech.Synthesis.SpeechSynthesizer
                    try {
                        $synth.SelectVoice('%s')
                    } catch {
                        $femaleVoice = $synth.GetInstalledVoices() | Where-Object { $_.Enabled -and ($_.VoiceInfo.Gender -eq 'Female' -or $_.VoiceInfo.Name -like '*Zira*') } | Select-Object -First 1
                        if ($femaleVoice) {
                            $synth.SelectVoice($femaleVoice.VoiceInfo.Name)
                        }
                    }
                    $synth.Rate = %d
                    $synth.Volume = 100
                    $synth.Speak('%s')
                    """.formatted(voiceName, speechRate, escapedText);

                Files.writeString(tempScript, script, StandardCharsets.UTF_8);

                ProcessBuilder pb = new ProcessBuilder(
                        "powershell.exe",
                        "-NoProfile",
                        "-ExecutionPolicy", "Bypass",
                        "-File", tempScript.toAbsolutePath().toString()
                );
                pb.redirectErrorStream(true);
                Process process = pb.start();
                activeSpeechProcess.set(process);

                try {
                    process.waitFor();
                } finally {
                    activeSpeechProcess.compareAndSet(process, null);
                }
            } finally {
                Files.deleteIfExists(tempScript);
            }

            log.info("[TTS] Speech playback complete.");

        } catch (Exception e) {
            log.error("[TTS] Speech synthesis failed: {}", e.getMessage(), e);
        }
    }

    /**
     * Strips markdown syntax, urls, and code blocks so speech output sounds natural.
     */
    private String cleanMarkdownForSpeech(String text) {
        // Remove code blocks
        String clean = text.replaceAll("```[\\s\\S]*?```", " Code snippet. ");
        // Remove inline code
        clean = clean.replaceAll("`([^`]+)`", "$1");
        // Remove URLs
        clean = clean.replaceAll("https?://\\S+", "");
        // Remove markdown headers
        clean = clean.replaceAll("#{1,6}\\s*", "");
        // Remove bold/italic markers
        clean = clean.replaceAll("[*_~]", "");
        // Remove list bullets
        clean = clean.replaceAll("^[\\s]*[-*+]\\s+", "");
        // Replace multiple newlines or spaces with single space
        clean = clean.replaceAll("\\s+", " ").trim();
        return clean;
    }
}
