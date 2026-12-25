package com.netra;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;

import java.io.IOException;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * NETRA (नेत्र) – Personal AI Assistant
 * Main Spring Boot entry point.
 */
@SpringBootApplication
public class NetraApplication {

    private static final Logger log = LoggerFactory.getLogger(NetraApplication.class);
    private static final int DEFAULT_PORT = 8080;
    private static final int MAX_FALLBACK_PORT = 8090;

    public static void main(String[] args) {
        System.setProperty("java.awt.headless", "false");
        int port = resolveAvailablePort(args);
        System.setProperty("server.port", String.valueOf(port));
        writeActivePortFile(port);
        log.info("[NETRA] Starting daemon on http://127.0.0.1:{}", port);

        new SpringApplicationBuilder(NetraApplication.class)
                .headless(false)
                .run(args);
    }

    private static int resolveAvailablePort(String[] args) {
        for (String arg : args) {
            if (arg != null && arg.startsWith("--server.port=")) {
                return parsePort(arg.substring("--server.port=".length()), DEFAULT_PORT);
            }
        }
        String envPort = System.getenv("SERVER_PORT");
        if (envPort != null && !envPort.isBlank()) {
            return parsePort(envPort.trim(), DEFAULT_PORT);
        }
        for (int candidate = DEFAULT_PORT; candidate <= MAX_FALLBACK_PORT; candidate++) {
            try (ServerSocket socket = new ServerSocket(candidate)) {
                socket.setReuseAddress(true);
                return candidate;
            } catch (IOException ignored) {
                log.warn("[NETRA] Port {} is busy, trying next port…", candidate);
            }
        }
        return DEFAULT_PORT;
    }

    private static int parsePort(String raw, int fallback) {
        try {
            return Integer.parseInt(raw);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static void writeActivePortFile(int port) {
        try {
            Path appData = resolveAppDataDir();
            Files.createDirectories(appData);
            Files.writeString(appData.resolve("daemon.port"), String.valueOf(port), StandardCharsets.UTF_8);
        } catch (Exception e) {
            log.debug("[NETRA] Could not write daemon.port: {}", e.getMessage());
        }
    }

    public static Path resolveAppDataDir() {
        String localAppData = System.getenv("LOCALAPPDATA");
        if (localAppData != null && !localAppData.isBlank()) {
            return Path.of(localAppData, "NETRA");
        }
        return Path.of(System.getProperty("user.home"), ".local", "share", "netra");
    }
}
