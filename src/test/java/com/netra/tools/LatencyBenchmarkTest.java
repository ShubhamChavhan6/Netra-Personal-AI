package com.netra.tools;

import com.netra.config.TurnSafeChatMemory;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.UserMessage;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Lightweight local latency benchmark (no API keys required).
 * Run with:  .\mvnw.cmd test -Dtest=LatencyBenchmarkTest
 */
class LatencyBenchmarkTest {

    private static final int ITERATIONS = 30;

    @Test
    void benchmarkLocalHotPaths() {
        MediaAndSystemTool mediaTool = new MediaAndSystemTool(k -> {});
        DesktopActionTool desktopTool = new DesktopActionTool(url -> "Opened " + url, u -> "{\"videoId\":\"9d3SeQviWkI\"}");
        TurnSafeChatMemory memory = new TurnSafeChatMemory(40);

        // Warm-up
        mediaTool.getSystemStatus();
        desktopTool.playOnYouTube("lofi beats");
        memory.add(UserMessage.from("warmup"));
        memory.add(AiMessage.from("ok"));

        List<Double> sysStatusMs = measure(ITERATIONS, mediaTool::getSystemStatus);
        List<Double> youtubeResolveMs = measure(ITERATIONS, () -> desktopTool.playOnYouTube("lofi beats"));
        List<Double> memoryTurnMs = measure(ITERATIONS, () -> {
            memory.add(UserMessage.from("ping"));
            memory.add(AiMessage.from("pong"));
            assertNotNull(memory.messages());
        });

        System.out.println("\n=== NETRA Local Hot-Path Latency Benchmark (n=" + ITERATIONS + ") ===");
        System.out.println("  Operation                         | p50 (ms) | p95 (ms)");
        System.out.println("  ----------------------------------+----------+---------");
        printRow("MediaAndSystemTool.getSystemStatus", sysStatusMs);
        printRow("DesktopActionTool.playOnYouTube   ", youtubeResolveMs);
        printRow("TurnSafeChatMemory (add+read)     ", memoryTurnMs);
        System.out.println("=================================================================\n");
    }

    private List<Double> measure(int n, Runnable task) {
        List<Double> samples = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            long start = System.nanoTime();
            task.run();
            samples.add((System.nanoTime() - start) / 1_000_000.0);
        }
        Collections.sort(samples);
        return samples;
    }

    private void printRow(String label, List<Double> sortedMs) {
        double p50 = percentile(sortedMs, 0.50);
        double p95 = percentile(sortedMs, 0.95);
        System.out.printf("  %s | %8.3f | %8.3f%n", label, p50, p95);
    }

    private double percentile(List<Double> sorted, double p) {
        int idx = (int) Math.ceil(p * sorted.size()) - 1;
        return sorted.get(Math.max(0, Math.min(idx, sorted.size() - 1)));
    }
}
