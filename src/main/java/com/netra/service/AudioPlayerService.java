package com.netra.service;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * AudioPlayerService — Handles subtle audio notifications and low-latency text-to-speech output.
 *
 * Chime: Synthesized mathematically in RAM using smooth sine waves. Zero disk I/O.
 * Speech: Uses a single persistent native Windows SpeechSynthesizer (SAPI) PowerShell worker
 * communicated over stdin/stdout (eliminates cold powershell.exe startup and temp .ps1 disk I/O
 * on every voice turn).
 */
@Service
public class AudioPlayerService {

    private static final Logger log = LoggerFactory.getLogger(AudioPlayerService.class);
    private static final String DONE_MARKER = "__NETRA_TTS_DONE__";

    @Value("${netra.tts.enabled:true}")
    private boolean ttsEnabled;

    @Value("${netra.tts.voice-name:Microsoft Zira Desktop}")
    private String voiceName;

    @Value("${netra.tts.rate:2}")
    private int speechRate;

    private final Object workerLock = new Object();
    private volatile Process workerProcess;
    private volatile BufferedWriter workerStdin;
    private volatile BufferedReader workerStdout;

    @PostConstruct
    public void warmUp() {
        if (!ttsEnabled) {
            return;
        }
        Thread.ofVirtual()
                .name("netra-tts-warmup")
                .start(() -> {
                    synchronized (workerLock) {
                        ensureWorkerRunning();
                    }
                });
    }

    @PreDestroy
    public void shutdown() {
        stopSpeaking();
    }

    /**
     * Emits a pleasant, modern dual-frequency wake chime (Zero external audio files).
     */
    public void playChime() {
        playTwoTone(587.33, 880.00, 75, 110);
    }

    /**
     * Emits a soft descending dismiss chime when cancelling, stopping, or going to sleep.
     */
    public void playDismissChime() {
        playTwoTone(784.00, 392.00, 70, 110);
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
     * The persistent worker restarts automatically on the next speak() call.
     */
    public void stopSpeaking() {
        Process proc = workerProcess;
        workerProcess = null;
        workerStdin = null;
        workerStdout = null;
        if (proc != null && proc.isAlive()) {
            log.info("[TTS] Interrupting active speech playback.");
            proc.destroyForcibly();
        }
    }

    /**
     * Speaks the assistant's reply through the persistent Windows TTS worker.
     * Blocks until playback completes so the follow-up window starts precisely after speech ends.
     */
    public void speak(String rawText) {
        if (!ttsEnabled || rawText == null || rawText.isBlank()) {
            return;
        }

        String spokenText = cleanMarkdownForSpeech(rawText);
        if (spokenText.isBlank()) {
            return;
        }

        long startNs = System.nanoTime();
        String b64 = Base64.getEncoder().encodeToString(spokenText.getBytes(StandardCharsets.UTF_8));

        synchronized (workerLock) {
            if (!ensureWorkerRunning()) {
                log.warn("[TTS] Persistent TTS worker unavailable.");
                return;
            }
            try {
                BufferedWriter stdin = workerStdin;
                BufferedReader stdout = workerStdout;
                if (stdin == null || stdout == null) {
                    return;
                }
                stdin.write(b64);
                stdin.newLine();
                stdin.flush();

                String line;
                while ((line = stdout.readLine()) != null) {
                    if (DONE_MARKER.equals(line.trim())) {
                        break;
                    }
                }
                long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;
                log.info("[TTS] Spoken reply ({} chars) finished in {} ms.", spokenText.length(), elapsedMs);
            } catch (IOException e) {
                log.debug("[TTS] Worker interrupted or exited: {}", e.getMessage());
                stopSpeaking();
            }
        }
    }

    private boolean ensureWorkerRunning() {
        if (workerProcess != null && workerProcess.isAlive() && workerStdin != null && workerStdout != null) {
            return true;
        }
        try {
            long startNs = System.nanoTime();
            String safeVoice = voiceName.replace("'", "''");
            String initScript = """
                Add-Type -AssemblyName System.Speech
                $synth = New-Object System.Speech.Synthesis.SpeechSynthesizer
                try { $synth.SelectVoice('%s') } catch {
                    $fv = $synth.GetInstalledVoices() | Where-Object { $_.Enabled -and ($_.VoiceInfo.Gender -eq 'Female' -or $_.VoiceInfo.Name -like '*Zira*') } | Select-Object -First 1
                    if ($fv) { $synth.SelectVoice($fv.VoiceInfo.Name) }
                }
                $synth.Rate = %d
                $synth.Volume = 100
                [Console]::OutputEncoding = [System.Text.Encoding]::UTF8
                while ($null -ne ($line = [Console]::In.ReadLine())) {
                    if ($line -eq '') { continue }
                    try {
                        $txt = [System.Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($line))
                        $synth.Speak($txt)
                    } catch { }
                    [Console]::Out.WriteLine('%s')
                    [Console]::Out.Flush()
                }
                """.formatted(safeVoice, speechRate, DONE_MARKER);

            String encodedCmd = Base64.getEncoder().encodeToString(initScript.getBytes(StandardCharsets.UTF_16LE));
            ProcessBuilder pb = new ProcessBuilder(
                    "powershell.exe",
                    "-NoProfile",
                    "-ExecutionPolicy", "Bypass",
                    "-EncodedCommand", encodedCmd
            );
            pb.redirectErrorStream(true);
            Process proc = pb.start();
            workerProcess = proc;
            workerStdin = new BufferedWriter(new OutputStreamWriter(proc.getOutputStream(), StandardCharsets.UTF_8));
            workerStdout = new BufferedReader(new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8));
            log.info("[TTS] Persistent Windows SAPI worker started in {} ms.", (System.nanoTime() - startNs) / 1_000_000L);
            return true;
        } catch (Exception e) {
            log.error("[TTS] Failed to start persistent TTS worker: {}", e.getMessage(), e);
            return false;
        }
    }

    /**
     * Strips markdown syntax, urls, and code blocks so speech output sounds natural.
     */
    private String cleanMarkdownForSpeech(String text) {
        String clean = text.replaceAll("```[\\s\\S]*?```", " Code snippet. ");
        clean = clean.replaceAll("`([^`]+)`", "$1");
        clean = clean.replaceAll("https?://\\S+", "");
        clean = clean.replaceAll("#{1,6}\\s*", "");
        clean = clean.replaceAll("[*_~]", "");
        clean = clean.replaceAll("^[\\s]*[-*+]\\s+", "");
        clean = clean.replaceAll("\\s+", " ").trim();
        return clean;
    }
}
