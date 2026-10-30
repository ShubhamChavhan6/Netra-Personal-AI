package com.netra.tools;

import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.agent.tool.P;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.Desktop;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * SystemTools — NETRA's local OS actuator and file system navigator.
 *
 * Provides:
 *   1. findFile()  → Scans the user's home directory (up to 4 levels deep)
 *   2. launchApp() → Starts desktop applications via ProcessBuilder
 *   3. openUrl()   → Opens websites in the default web browser
 */
public class SystemTools {

    private static final Logger log = LoggerFactory.getLogger(SystemTools.class);

    private static final int MAX_FILE_DEPTH = 4;
    private static final int MAX_FILE_RESULTS = 20;

    private static final Map<String, String[]> APP_REGISTRY = Map.ofEntries(
        Map.entry("intellij",           new String[]{"cmd", "/c", "start", "idea64.exe"}),
        Map.entry("intellij idea",      new String[]{"cmd", "/c", "start", "idea64.exe"}),
        Map.entry("vscode",             new String[]{"cmd", "/c", "start", "code"}),
        Map.entry("vs code",            new String[]{"cmd", "/c", "start", "code"}),
        Map.entry("visual studio code", new String[]{"cmd", "/c", "start", "code"}),
        Map.entry("notepad",            new String[]{"notepad.exe"}),
        Map.entry("notepad++",          new String[]{"cmd", "/c", "start", "notepad++.exe"}),
        Map.entry("terminal",           new String[]{"cmd", "/c", "start", "wt.exe"}),
        Map.entry("windows terminal",   new String[]{"cmd", "/c", "start", "wt.exe"}),
        Map.entry("powershell",         new String[]{"cmd", "/c", "start", "powershell.exe"}),
        Map.entry("cmd",                new String[]{"cmd", "/c", "start", "cmd.exe"}),
        Map.entry("file explorer",      new String[]{"explorer.exe"}),
        Map.entry("explorer",           new String[]{"explorer.exe"}),
        Map.entry("calculator",         new String[]{"calc.exe"}),
        Map.entry("chrome",             new String[]{"cmd", "/c", "start", "chrome.exe"}),
        Map.entry("firefox",            new String[]{"cmd", "/c", "start", "firefox.exe"}),
        Map.entry("edge",               new String[]{"cmd", "/c", "start", "msedge.exe"}),
        Map.entry("spotify",            new String[]{"cmd", "/c", "start", "spotify.exe"}),
        Map.entry("slack",              new String[]{"cmd", "/c", "start", "slack.exe"}),
        Map.entry("discord",            new String[]{"cmd", "/c", "start", "discord.exe"}),
        Map.entry("postman",            new String[]{"cmd", "/c", "start", "Postman.exe"}),
        Map.entry("docker",             new String[]{"cmd", "/c", "start", "Docker Desktop.exe"})
    );

    @Tool("Searches the user's home directory for files or folders matching a keyword. "
            + "Use this when the user asks to 'find', 'locate', or 'where is' a specific file or folder.")
    public String findFile(@P("The file name, extension, or keyword to search for") String keyword) {
        Path homeDir = Path.of(System.getProperty("user.home"));
        log.info("[SystemTools] Searching for '{}' in {} (depth <= {})", keyword, homeDir, MAX_FILE_DEPTH);

        List<String> matches = new ArrayList<>();
        String lowerKeyword = keyword.toLowerCase();

        try (Stream<Path> stream = Files.walk(homeDir, MAX_FILE_DEPTH)) {
            stream
                .filter(p -> !isExcludedDir(p))
                .filter(p -> p.getFileName() != null && p.getFileName().toString().toLowerCase().contains(lowerKeyword))
                .limit(MAX_FILE_RESULTS)
                .forEach(p -> matches.add(p.toAbsolutePath().toString()));
        } catch (IOException e) {
            log.error("[SystemTools] File search failed: {}", e.getMessage());
            return "ERROR: File search failed — " + e.getMessage();
        }

        if (matches.isEmpty()) {
            return String.format("No files matching '%s' were found in %s (searched %d levels deep).",
                    keyword, homeDir, MAX_FILE_DEPTH);
        }

        log.info("[SystemTools] Found {} match(es) for '{}'.", matches.size(), keyword);
        return "Found " + matches.size() + " result(s):\n" + String.join("\n", matches);
    }

    @Tool("Launches an installed desktop application by name. "
            + "Use this when the user asks to 'open', 'launch', or 'start' an application like "
            + "VS Code, IntelliJ, Chrome, Spotify, Notepad, Terminal, Calculator, etc.")
    public String launchApp(@P("The application name to launch, e.g. 'IntelliJ', 'Chrome', 'Spotify'") String appName) {
        log.info("[SystemTools] Attempting to launch application: '{}'", appName);

        String key = appName.trim().toLowerCase();
        String[] command = APP_REGISTRY.get(key);

        if (command == null) {
            command = APP_REGISTRY.entrySet().stream()
                    .filter(e -> e.getKey().contains(key) || key.contains(e.getKey()))
                    .map(Map.Entry::getValue)
                    .findFirst()
                    .orElse(null);
        }

        if (command == null) {
            return String.format(
                "'%s' is not in NETRA's registered applications. Registered apps: %s.",
                appName, String.join(", ", APP_REGISTRY.keySet())
            );
        }

        try {
            new ProcessBuilder(command).inheritIO().start();
            log.info("[SystemTools] Successfully launched '{}'.", appName);
            return "Launched " + appName + " successfully.";
        } catch (Exception e) {
            log.error("[SystemTools] Failed to launch '{}': {}", appName, e.getMessage());
            return "ERROR: Could not launch " + appName + " — " + e.getMessage();
        }
    }

    @Tool("Opens a URL in the user's default web browser. "
            + "Use this when the user asks to open a website or web link.")
    public String openUrl(@P("The full URL to open, including https://") String url) {
        log.info("[SystemTools] Opening URL: {}", url);

        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            url = "https://" + url;
        }

        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(new URI(url));
                return "Opened " + url + " in your default browser.";
            } else {
                new ProcessBuilder("cmd", "/c", "start", url).start();
                return "Opened " + url + " via Windows shell.";
            }
        } catch (Exception e) {
            log.error("[SystemTools] Failed to open URL '{}': {}", url, e.getMessage());
            return "ERROR: Could not open URL — " + e.getMessage();
        }
    }

    private boolean isExcludedDir(Path path) {
        String name = path.getFileName() == null ? "" : path.getFileName().toString();
        if (name.startsWith(".")) return true;
        return switch (name.toLowerCase()) {
            case "node_modules", "target", "build", ".git",
                 "appdata", "application data", "__pycache__",
                 ".gradle", ".m2" -> true;
            default -> false;
        };
    }
}
