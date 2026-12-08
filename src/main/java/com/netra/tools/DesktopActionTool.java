package com.netra.tools;

import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.platform.win32.WinUser;
import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.agent.tool.P;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.Desktop;
import java.io.File;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * DesktopActionTool — NETRA's actuator.
 *
 * Provides comprehensive capabilities:
 *   1. openUrl()    → Opens any HTTP/HTTPS URL in the system default browser.
 *   2. launchApp()  → Starts installed applications, web apps, search queries, or Windows URIs.
 *   3. openFile()   → Opens local files in their default association.
 */
public class DesktopActionTool {

    private static final Logger log = LoggerFactory.getLogger(DesktopActionTool.class);

    private final Function<String, String> urlOpener;

    public DesktopActionTool() {
        this.urlOpener = null;
    }

    DesktopActionTool(Function<String, String> urlOpener) {
        this.urlOpener = urlOpener;
    }

    private static final Map<String, List<String>> APP_CANDIDATES = Map.ofEntries(
        // Browsers
        Map.entry("chrome", List.of(
            "C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe",
            "C:\\Program Files (x86)\\Google\\Chrome\\Application\\chrome.exe",
            System.getenv("LOCALAPPDATA") + "\\Google\\Chrome\\Application\\chrome.exe",
            "chrome"
        )),
        Map.entry("google chrome", List.of(
            "C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe",
            "C:\\Program Files (x86)\\Google\\Chrome\\Application\\chrome.exe",
            System.getenv("LOCALAPPDATA") + "\\Google\\Chrome\\Application\\chrome.exe",
            "chrome"
        )),
        Map.entry("scroll", List.of( // Phonetic Whisper misrecognition for "Chrome"
            "C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe",
            "chrome"
        )),
        Map.entry("roma", List.of( // Phonetic Whisper misrecognition for "Chrome"
            "C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe",
            "chrome"
        )),
        Map.entry("crome", List.of(
            "C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe",
            "chrome"
        )),
        Map.entry("edge", List.of(
            "C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe",
            "C:\\Program Files\\Microsoft\\Edge\\Application\\msedge.exe",
            "msedge"
        )),
        Map.entry("microsoft edge", List.of(
            "C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe",
            "C:\\Program Files\\Microsoft\\Edge\\Application\\msedge.exe",
            "msedge"
        )),
        Map.entry("firefox", List.of(
            "C:\\Program Files\\Mozilla Firefox\\firefox.exe",
            "firefox"
        )),
        Map.entry("brave", List.of(
            "C:\\Program Files\\BraveSoftware\\Brave-Browser\\Application\\brave.exe",
            System.getenv("LOCALAPPDATA") + "\\BraveSoftware\\Brave-Browser\\Application\\brave.exe",
            "brave"
        )),

        // Web Apps & Search
        Map.entry("youtube", List.of("https://www.youtube.com")),
        Map.entry("google", List.of("https://www.google.com")),
        Map.entry("gmail", List.of("https://mail.google.com")),
        Map.entry("github", List.of("https://github.com")),
        Map.entry("netflix", List.of("https://www.netflix.com")),
        Map.entry("whatsapp", List.of("whatsapp:", "https://web.whatsapp.com")),
        Map.entry("twitter", List.of("https://x.com")),
        Map.entry("x", List.of("https://x.com")),
        Map.entry("reddit", List.of("https://www.reddit.com")),
        Map.entry("chatgpt", List.of("https://chatgpt.com")),
        Map.entry("maps", List.of("https://maps.google.com")),
        Map.entry("google maps", List.of("https://maps.google.com")),

        // Media & Audio
        Map.entry("spotify", List.of(
            System.getenv("APPDATA") + "\\Spotify\\Spotify.exe",
            System.getenv("LOCALAPPDATA") + "\\Microsoft\\WindowsApps\\Spotify.exe",
            "spotify:",
            "https://open.spotify.com"
        )),
        Map.entry("music", List.of(
            System.getenv("APPDATA") + "\\Spotify\\Spotify.exe",
            "spotify:",
            "https://open.spotify.com"
        )),

        // Development & Editors
        Map.entry("vscode", List.of(
            System.getenv("LOCALAPPDATA") + "\\Programs\\Microsoft VS Code\\Code.exe",
            "C:\\Program Files\\Microsoft VS Code\\Code.exe",
            "code"
        )),
        Map.entry("vs code", List.of(
            System.getenv("LOCALAPPDATA") + "\\Programs\\Microsoft VS Code\\Code.exe",
            "C:\\Program Files\\Microsoft VS Code\\Code.exe",
            "code"
        )),
        Map.entry("code", List.of(
            System.getenv("LOCALAPPDATA") + "\\Programs\\Microsoft VS Code\\Code.exe",
            "code"
        )),
        Map.entry("visual studio code", List.of(
            System.getenv("LOCALAPPDATA") + "\\Programs\\Microsoft VS Code\\Code.exe",
            "C:\\Program Files\\Microsoft VS Code\\Code.exe",
            "code"
        )),
        Map.entry("intellij", List.of("idea64.exe", "idea")),
        Map.entry("intellij idea", List.of("idea64.exe", "idea")),
        Map.entry("notepad", List.of("notepad.exe")),
        Map.entry("notepad++", List.of("C:\\Program Files\\Notepad++\\notepad++.exe", "notepad++.exe")),

        // Windows System Tools & Utilities
        Map.entry("calculator", List.of("calc.exe", "calculator:")),
        Map.entry("calc", List.of("calc.exe")),
        Map.entry("terminal", List.of("wt.exe", "powershell.exe")),
        Map.entry("windows terminal", List.of("wt.exe", "powershell.exe")),
        Map.entry("powershell", List.of("powershell.exe")),
        Map.entry("cmd", List.of("cmd.exe")),
        Map.entry("command prompt", List.of("cmd.exe")),
        Map.entry("explorer", List.of("explorer.exe")),
        Map.entry("file explorer", List.of("explorer.exe")),
        Map.entry("files", List.of("explorer.exe")),
        Map.entry("settings", List.of("ms-settings:")),
        Map.entry("windows settings", List.of("ms-settings:")),
        Map.entry("camera", List.of("microsoft.windows.camera:")),
        Map.entry("clock", List.of("ms-clock:")),
        Map.entry("store", List.of("ms-windows-store:")),

        // Communication
        Map.entry("slack", List.of(System.getenv("LOCALAPPDATA") + "\\slack\\slack.exe", "slack.exe")),
        Map.entry("discord", List.of(System.getenv("LOCALAPPDATA") + "\\Discord\\Update.exe --processStart Discord.exe", "discord.exe")),
        Map.entry("postman", List.of(System.getenv("LOCALAPPDATA") + "\\Postman\\Postman.exe", "postman.exe"))
    );

    @Tool("Opens a URL in the user's default web browser. "
            + "Use this when the user asks to open a website, web link, or online service.")
    public String openUrl(@P("The full URL to open, including https://") String url) {
        log.info("[DesktopActionTool] Opening URL: {}", url);

        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            url = "https://" + url;
        }

        if (urlOpener != null) {
            return urlOpener.apply(url);
        }

        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(new URI(url));
                log.info("[DesktopActionTool] Opened '{}' in default browser.", url);
                return "Opened " + url + " in your default browser.";
            } else {
                new ProcessBuilder("cmd", "/c", "start", "", url).start();
                return "Opened " + url + " via Windows shell.";
            }
        } catch (Exception e) {
            try {
                new ProcessBuilder("cmd", "/c", "start", "", url).start();
                return "Opened " + url + " via Windows shell.";
            } catch (Exception ex) {
                log.error("[DesktopActionTool] Failed to open URL '{}': {}", url, ex.getMessage());
                return "ERROR: Could not open URL — " + ex.getMessage();
            }
        }
    }

    @Tool("Launches an installed desktop application, web service, or search query. "
            + "Use this when the user asks to 'open', 'launch', 'start', or 'play' an application or service. "
            + "Supported apps include: Chrome, YouTube, Spotify, Google, VS Code, Terminal, Notepad, Calculator, WhatsApp, Settings.")
    public String launchApp(@P("The application name or command, e.g. 'Chrome', 'YouTube', 'Spotify', 'play lofi on youtube'") String appName) {
        if (appName == null || appName.isBlank()) {
            return "No application name provided.";
        }

        log.info("[DesktopActionTool] Attempting to launch: '{}'", appName);
        String raw = appName.trim();
        String lower = raw.toLowerCase();

        // 1. Check for YouTube search / play command
        if (lower.startsWith("play ") || lower.contains(" on youtube") || lower.contains(" in youtube")) {
            String query = lower.replaceFirst("^play\\s+", "")
                                .replaceFirst("\\s+on youtube$", "")
                                .replaceFirst("\\s+in youtube$", "")
                                .trim();
            String encoded = URLEncoder.encode(query, StandardCharsets.UTF_8);
            String ytUrl = "https://www.youtube.com/results?search_query=" + encoded;
            log.info("[DesktopActionTool] Playing/Searching on YouTube: '{}' -> {}", query, ytUrl);
            openUrl(ytUrl);
            return "Playing '" + query + "' on YouTube.";
        }

        // 2. Check for Google search command
        if (lower.startsWith("search for ") || lower.startsWith("search ") || lower.contains(" on google")) {
            String query = lower.replaceFirst("^search for\\s+", "")
                                .replaceFirst("^search\\s+", "")
                                .replaceFirst("\\s+on google$", "")
                                .trim();
            String encoded = URLEncoder.encode(query, StandardCharsets.UTF_8);
            String googleUrl = "https://www.google.com/search?q=" + encoded;
            log.info("[DesktopActionTool] Searching on Google: '{}' -> {}", query, googleUrl);
            openUrl(googleUrl);
            return "Searching for '" + query + "' on Google.";
        }

        // 3. Check for web domain pattern (e.g. youtube.com, github.com, etc.)
        if (lower.matches("^[a-z0-9-]+(\\.[a-z]{2,})+(/.*)?$")) {
            return openUrl("https://" + lower);
        }

        // 4. Match against application registry
        List<String> candidates = APP_CANDIDATES.get(lower);
        if (candidates == null) {
            candidates = APP_CANDIDATES.entrySet().stream()
                    .filter(e -> {
                        String key = e.getKey();
                        if (key.equalsIgnoreCase(lower)) return true;
                        if (key.length() <= 2) {
                            return lower.equals(key);
                        }
                        return lower.equals(key)
                                || lower.startsWith(key + " ")
                                || lower.endsWith(" " + key)
                                || lower.contains(" " + key + " ");
                    })
                    .map(Map.Entry::getValue)
                    .findFirst()
                    .orElse(null);
        }

        if (candidates != null) {
            for (String candidate : candidates) {
                if (candidate == null || candidate.isBlank() || candidate.startsWith("null\\")) continue;

                // URL target
                if (candidate.startsWith("http://") || candidate.startsWith("https://")) {
                    return openUrl(candidate);
                }

                // URI protocol handler (e.g., spotify:, ms-settings:, calc:)
                if (candidate.endsWith(":") || candidate.contains("://")) {
                    try {
                        new ProcessBuilder("cmd", "/c", "start", "", candidate).start();
                        log.info("[DesktopActionTool] Launched protocol URI: '{}'", candidate);
                        return "Launched " + appName + " successfully.";
                    } catch (Exception ignored) {}
                }

                // Absolute file path (supports spaces in user profile path plus CLI args)
                if (candidate.contains(":\\")) {
                    String exePath = candidate;
                    String extraArgs = "";
                    int exeEnd = candidate.toLowerCase().indexOf(".exe ");
                    if (exeEnd > 0) {
                        exePath = candidate.substring(0, exeEnd + 4);
                        extraArgs = candidate.substring(exeEnd + 5).trim();
                    }
                    File file = new File(exePath);
                    if (file.exists()) {
                        try {
                            List<String> cmd = new ArrayList<>(List.of("cmd", "/c", "start", "", exePath));
                            if (!extraArgs.isEmpty()) {
                                cmd.addAll(List.of(extraArgs.split("\\s+")));
                            }
                            new ProcessBuilder(cmd).start();
                            log.info("[DesktopActionTool] Launched via full path: '{}'", exePath);
                            return "Launched " + appName + " successfully.";
                        } catch (Exception e) {
                            log.warn("[DesktopActionTool] Failed launching '{}': {}", exePath, e.getMessage());
                        }
                    }
                } else {
                    // Command name in PATH
                    try {
                        new ProcessBuilder("cmd", "/c", "start", "", candidate).start();
                        log.info("[DesktopActionTool] Launched command: '{}'", candidate);
                        return "Launched " + appName + " successfully.";
                    } catch (Exception e) {
                        log.warn("[DesktopActionTool] Failed launching '{}': {}", candidate, e.getMessage());
                    }
                }
            }
        }

        // 5. Fallback: Attempt generic Windows start command for unregistered apps
        try {
            log.info("[DesktopActionTool] Attempting generic Windows shell launch for unregistered app: '{}'", raw);
            new ProcessBuilder("cmd", "/c", "start", "", raw).start();
            return "Dispatched launch request for " + appName + " ('" + appName + "' is not in NETRA's application registry).";
        } catch (Exception e) {
            log.warn("[DesktopActionTool] Generic launch failed for '{}': {}", raw, e.getMessage());
        }

        return String.format(
            "Could not launch '%s'. '%s' is not in NETRA's application registry. Registered apps: %s.",
            appName, appName, String.join(", ", APP_CANDIDATES.keySet())
        );
    }

    @Tool("Minimizes an open application window by its name or title (e.g. 'Antigravity', 'Chrome', 'Spotify', or 'active window'). "
            + "Use this when the user asks to minimize a window or application.")
    public String minimizeWindow(@P("The name or title of the window to minimize, e.g. 'Antigravity', 'Chrome', or 'active'") String appName) {
        log.info("[DesktopActionTool] Minimizing window: '{}'", appName);
        try {
            if (appName == null || appName.isBlank() || appName.equalsIgnoreCase("active") || appName.equalsIgnoreCase("this")) {
                HWND activeHwnd = User32.INSTANCE.GetForegroundWindow();
                if (activeHwnd != null) {
                    User32.INSTANCE.ShowWindow(activeHwnd, WinUser.SW_MINIMIZE);
                    return "Minimized active window.";
                }
            }

            final String target = (appName == null ? "" : appName.trim().toLowerCase());
            final boolean[] found = {false};
            User32.INSTANCE.EnumWindows((hwnd, data) -> {
                char[] windowText = new char[512];
                User32.INSTANCE.GetWindowText(hwnd, windowText, 512);
                String title = new String(windowText).trim().toLowerCase();
                if (User32.INSTANCE.IsWindowVisible(hwnd) && title.contains(target)) {
                    User32.INSTANCE.ShowWindow(hwnd, WinUser.SW_MINIMIZE);
                    found[0] = true;
                    return false;
                }
                return true;
            }, null);

            if (found[0]) {
                return "Minimized " + appName + " window.";
            } else {
                return "Requested minimize for " + appName + ".";
            }
        } catch (Throwable t) {
            log.error("[DesktopActionTool] Failed to minimize window: {}", t.getMessage());
            return "Could not minimize " + appName + ": " + t.getMessage();
        }
    }

    @Tool("Opens a local file or document in its default desktop application. "
            + "Use this when the user asks to 'open', 'launch', or 'view' a specific file found on their system.")
    public String openFile(@P("The absolute path or name of the file to open") String filePath) {
        log.info("[DesktopActionTool] Opening local file: '{}'", filePath);

        try {
            File file = new File(filePath);
            if (file.exists()) {
                if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                    Desktop.getDesktop().open(file);
                    return "Opened file: " + file.getName();
                } else {
                    new ProcessBuilder("cmd", "/c", "start", "", file.getAbsolutePath()).start();
                    return "Opened file: " + file.getName();
                }
            } else {
                new ProcessBuilder("cmd", "/c", "start", "", filePath).start();
                return "Dispatched open request for: " + filePath;
            }
        } catch (Exception e) {
            log.error("[DesktopActionTool] Failed to open file '{}': {}", filePath, e.getMessage());
            return "ERROR: Could not open file — " + e.getMessage();
        }
    }
}
