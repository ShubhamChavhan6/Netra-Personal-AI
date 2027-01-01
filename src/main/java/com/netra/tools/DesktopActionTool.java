package com.netra.tools;

import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.platform.win32.WinDef.LPARAM;
import com.sun.jna.platform.win32.WinDef.WPARAM;
import com.sun.jna.platform.win32.WinUser;
import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.KeyEvent;
import java.io.File;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * DesktopActionTool — NETRA's Windows desktop actuator.
 *
 * Capabilities:
 *   - playOnYouTube(): Queries YouTube search HTML, extracts the first valid 11-char videoId,
 *     and opens https://www.youtube.com/watch?v=<id>&autoplay=1 directly (with search fallback).
 *   - launchApp(): Launches desktop apps, web apps, folders, and search queries with verification.
 *   - openUrl() / openFile() / openFolder(): Context-aware opening with duplicate-tab throttling.
 *   - minimizeWindow() / maximizeWindow() / closeApp(): Native Win32 window control.
 *   - typeTextSafely(): Focus-verified Robot typing without hardcoded screen coordinates.
 *   - getCurrentDateTime(): Local system clock lookup.
 */
public class DesktopActionTool {

    private static final Logger log = LoggerFactory.getLogger(DesktopActionTool.class);

    private static final Pattern YOUTUBE_VIDEO_ID_PATTERN =
            Pattern.compile("\"videoId\":\"([a-zA-Z0-9_-]{11})\"");
    private static final long DUPLICATE_URL_COOLDOWN_MS = 3500L;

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

        // Web Apps & Services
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
        Map.entry("instagram", List.of("https://www.instagram.com")),
        Map.entry("linkedin", List.of("https://www.linkedin.com")),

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
        Map.entry("paint", List.of("mspaint.exe")),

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
        Map.entry("task manager", List.of("taskmgr.exe")),
        Map.entry("settings", List.of("ms-settings:")),
        Map.entry("windows settings", List.of("ms-settings:")),
        Map.entry("camera", List.of("microsoft.windows.camera:")),
        Map.entry("clock", List.of("ms-clock:")),
        Map.entry("store", List.of("ms-windows-store:")),

        // Office & Productivity
        Map.entry("word", List.of("winword.exe")),
        Map.entry("excel", List.of("excel.exe")),
        Map.entry("powerpoint", List.of("powerpnt.exe")),

        // Communication
        Map.entry("slack", List.of(System.getenv("LOCALAPPDATA") + "\\slack\\slack.exe", "slack.exe")),
        Map.entry("discord", List.of(System.getenv("LOCALAPPDATA") + "\\Discord\\Update.exe --processStart Discord.exe", "discord.exe")),
        Map.entry("postman", List.of(System.getenv("LOCALAPPDATA") + "\\Postman\\Postman.exe", "postman.exe"))
    );

    private static final List<String> PROTECTED_PROCESSES = List.of(
        "explorer", "svchost", "csrss", "lsass", "winlogon", "dwm", "system", "netra"
    );

    private volatile HttpClient httpClient;
    private final Function<String, String> urlOpener;
    private final Function<String, String> youtubeHtmlFetcher;
    private final ConcurrentHashMap<String, Boolean> launchAvailabilityCache = new ConcurrentHashMap<>();

    private String lastOpenedUrl = "";
    private long lastOpenedAtMs = 0L;

    public DesktopActionTool() {
        this(null, null);
    }

    DesktopActionTool(Function<String, String> urlOpener, Function<String, String> youtubeHtmlFetcher) {
        this.urlOpener = urlOpener;
        this.youtubeHtmlFetcher = youtubeHtmlFetcher;
    }

    private HttpClient httpClient() {
        if (httpClient == null) {
            synchronized (this) {
                if (httpClient == null) {
                    httpClient = HttpClient.newBuilder()
                            .connectTimeout(Duration.ofSeconds(10))
                            .followRedirects(HttpClient.Redirect.NORMAL)
                            .build();
                }
            }
        }
        return httpClient;
    }

    @Tool("Searches YouTube for a song, artist, or video query and opens the top video directly with autoplay enabled. "
            + "Always use this when the user asks to 'play' a song, music, or video on YouTube.")
    public String playOnYouTube(@P("The song, video title, or search query to play on YouTube") String query) {
        if (query == null || query.isBlank()) {
            return "Error: No YouTube search query provided.";
        }

        String cleanQuery = cleanYouTubeQuery(query);
        if (cleanQuery.isBlank()) {
            return "Error: YouTube query was empty after parsing.";
        }

        log.info("[DesktopActionTool] Resolving direct YouTube video for query: '{}'", cleanQuery);
        String encoded = URLEncoder.encode(cleanQuery, StandardCharsets.UTF_8);
        String searchUrl = "https://www.youtube.com/results?search_query=" + encoded;

        String videoId = fetchFirstYouTubeVideoId(searchUrl);
        if (videoId != null) {
            String watchUrl = "https://www.youtube.com/watch?v=" + videoId + "&autoplay=1";
            String openResult = openUrl(watchUrl);
            if (openResult.startsWith("Error:") || openResult.startsWith("ERROR:")) {
                return openResult;
            }
            return String.format("Successfully opened and playing: %s (Video ID: %s)", cleanQuery, videoId);
        }

        log.warn("[DesktopActionTool] No videoId extracted for '{}'. Falling back to YouTube search URL.", cleanQuery);
        String fallbackResult = openUrl(searchUrl);
        if (fallbackResult.startsWith("Error:") || fallbackResult.startsWith("ERROR:")) {
            return fallbackResult;
        }
        return "Opened YouTube search results for '" + cleanQuery + "' (no direct video ID matched).";
    }

    String extractFirstYouTubeVideoId(String html) {
        if (html == null || html.isEmpty()) {
            return null;
        }
        Matcher matcher = YOUTUBE_VIDEO_ID_PATTERN.matcher(html);
        return matcher.find() ? matcher.group(1) : null;
    }

    private String fetchFirstYouTubeVideoId(String searchUrl) {
        try {
            String html;
            if (youtubeHtmlFetcher != null) {
                html = youtubeHtmlFetcher.apply(searchUrl);
            } else {
                HttpRequest request = HttpRequest.newBuilder()
                        .uri(URI.create(searchUrl))
                        .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36")
                        .header("Accept-Language", "en-US,en;q=0.9")
                        .timeout(Duration.ofSeconds(10))
                        .GET()
                        .build();
                HttpResponse<String> response = httpClient().send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (response.statusCode() != 200) {
                    log.warn("[DesktopActionTool] YouTube search HTTP {} for {}", response.statusCode(), searchUrl);
                    return null;
                }
                html = response.body();
            }
            return extractFirstYouTubeVideoId(html);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("[DesktopActionTool] YouTube fetch interrupted.");
            return null;
        } catch (Exception e) {
            log.warn("[DesktopActionTool] YouTube direct-play lookup failed: {}", e.getMessage());
            return null;
        }
    }

    private String cleanYouTubeQuery(String raw) {
        return raw.trim()
                .replaceAll("(?i)^play\\s+", "")
                .replaceAll("(?i)\\s+(on|in)\\s+youtube$", "")
                .trim();
    }

    @Tool("Opens a URL in the user's default web browser. "
            + "Use this when the user asks to open a website, web link, or online service.")
    public String openUrl(@P("The full URL to open, including https://") String url) {
        if (url == null || url.isBlank()) {
            return "Error: No URL provided.";
        }
        String normalized = url.trim().replace(" ", "%20");
        if (!normalized.startsWith("http://") && !normalized.startsWith("https://")) {
            normalized = "https://" + normalized;
        }

        // Context-aware guard: avoid opening duplicate identical tabs within 3.5 seconds
        long now = System.currentTimeMillis();
        synchronized (this) {
            if (normalized.equalsIgnoreCase(lastOpenedUrl) && (now - lastOpenedAtMs) < DUPLICATE_URL_COOLDOWN_MS) {
                log.info("[DesktopActionTool] Suppressed duplicate tab open for '{}'.", normalized);
                return "Already opened " + normalized + ".";
            }
            lastOpenedUrl = normalized;
            lastOpenedAtMs = now;
        }

        log.info("[DesktopActionTool] Opening URL: {}", normalized);

        if (urlOpener != null) {
            return urlOpener.apply(normalized);
        }

        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(new URI(normalized));
                return "Successfully opened " + normalized + " in your default browser.";
            }
        } catch (Exception e) {
            log.debug("[DesktopActionTool] Desktop.browse fallback for '{}': {}", normalized, e.getMessage());
        }

        // Explorer handles query strings with '&' safely without cmd.exe command-chaining bugs
        try {
            Process proc = new ProcessBuilder("explorer.exe", normalized).start();
            proc.waitFor(300, TimeUnit.MILLISECONDS);
            return "Successfully opened " + normalized + " in your browser.";
        } catch (Exception e) {
            log.error("[DesktopActionTool] Failed to open URL '{}': {}", normalized, e.getMessage());
            return "Error: Could not open URL — " + e.getMessage();
        }
    }

    @Tool("Launches an installed desktop application, web service, or Google/YouTube query. "
            + "Use this when the user asks to 'open', 'launch', or 'start' an application.")
    public String launchApp(@P("The application name or command, e.g. 'Chrome', 'Spotify', 'VS Code', 'Calculator'") String appName) {
        if (appName == null || appName.isBlank()) {
            return "Error: No application name provided.";
        }

        log.info("[DesktopActionTool] Attempting to launch: '{}'", appName);
        String raw = appName.trim();
        String lower = raw.toLowerCase();

        // 1. Route YouTube play/search queries through direct-play resolver
        if (lower.startsWith("play ") || lower.contains(" on youtube") || lower.contains(" in youtube")) {
            return playOnYouTube(raw);
        }

        // 2. Google search command
        if (lower.startsWith("search for ") || lower.startsWith("search ") || lower.contains(" on google")) {
            String query = raw.replaceAll("(?i)^search for\\s+", "")
                              .replaceAll("(?i)^search\\s+", "")
                              .replaceAll("(?i)\\s+on google$", "")
                              .trim();
            String encoded = URLEncoder.encode(query, StandardCharsets.UTF_8);
            String googleUrl = "https://www.google.com/search?q=" + encoded;
            String res = openUrl(googleUrl);
            return res.startsWith("Error:") ? res : "Successfully opened Google search for '" + query + "'.";
        }

        // 3. Common Windows folder aliases
        String folderAlias = resolveFolderPath(lower);
        if (folderAlias != null) {
            return openFolder(raw);
        }

        // 4. Web domain pattern
        if (lower.matches("^[a-z0-9-]+(\\.[a-z]{2,})+(/.*)?$")) {
            return openUrl("https://" + lower);
        }

        // 5. Registry candidates
        List<String> candidates = findAppCandidates(lower);
        if (candidates != null) {
            for (String candidate : candidates) {
                if (candidate == null || candidate.isBlank() || candidate.startsWith("null\\")) {
                    continue;
                }

                if (candidate.startsWith("http://") || candidate.startsWith("https://")) {
                    return openUrl(candidate);
                }

                if (candidate.endsWith(":") || candidate.contains("://")) {
                    if (executeVerifiedShellStart(candidate)) {
                        log.info("[DesktopActionTool] Launched protocol URI: '{}'", candidate);
                        return "Successfully launched " + raw + ".";
                    }
                    continue;
                }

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
                        List<String> cmd = new ArrayList<>(List.of("cmd", "/c", "start", "", exePath));
                        if (!extraArgs.isEmpty()) {
                            cmd.addAll(List.of(extraArgs.split("\\s+")));
                        }
                        if (executeVerifiedCommand(cmd)) {
                            log.info("[DesktopActionTool] Launched via full path: '{}'", exePath);
                            return "Successfully launched " + raw + ".";
                        }
                    }
                } else {
                    if (executeVerifiedShellStart(candidate)) {
                        log.info("[DesktopActionTool] Launched command: '{}'", candidate);
                        return "Successfully launched " + raw + ".";
                    }
                }
            }
            return "Error: Could not launch '" + raw + "' — none of its installed paths succeeded.";
        }

        // 6. Unregistered app fallback — verify exit code before claiming success
        if (executeVerifiedShellStart(raw)) {
            return "Successfully launched " + raw + ".";
        }

        return String.format(
            "Error: '%s' is not in NETRA's application registry and could not be started by Windows.",
            raw
        );
    }

    @Tool("Opens a user folder (such as Downloads, Documents, Desktop, Pictures, Videos, Music, Home) or directory path in File Explorer.")
    public String openFolder(@P("Folder name or path, e.g. 'Downloads', 'Documents', 'Desktop'") String folderName) {
        if (folderName == null || folderName.isBlank()) {
            return "Error: No folder name provided.";
        }

        String resolved = resolveFolderPath(folderName.trim().toLowerCase());
        if (resolved == null) {
            resolved = folderName.trim();
        }

        File dir = new File(resolved);
        if (!dir.exists() || !dir.isDirectory()) {
            return "Error: Folder does not exist: " + resolved;
        }

        try {
            new ProcessBuilder("explorer.exe", dir.getAbsolutePath()).start();
            log.info("[DesktopActionTool] Opened folder: {}", dir.getAbsolutePath());
            return "Successfully opened folder: " + dir.getAbsolutePath();
        } catch (Exception e) {
            return "Error: Could not open folder — " + e.getMessage();
        }
    }

    @Tool("Minimizes an open application window by its name or title (e.g. 'Antigravity', 'Chrome', 'Spotify', or 'active').")
    public String minimizeWindow(@P("Window title substring or 'active'") String appName) {
        return controlWindowVisibility(appName, WinUser.SW_MINIMIZE, "minimized");
    }

    @Tool("Maximizes an open application window by its name or title (e.g. 'Chrome', 'VS Code', or 'active').")
    public String maximizeWindow(@P("Window title substring or 'active'") String appName) {
        return controlWindowVisibility(appName, WinUser.SW_MAXIMIZE, "maximized");
    }

    @Tool("Closes a running desktop application or window cleanly by its name or title (e.g. 'Notepad', 'Calculator', 'Chrome').")
    public String closeApp(@P("The application or window name to close") String appName) {
        if (appName == null || appName.isBlank()) {
            return "Error: Specify which application to close.";
        }
        String target = appName.trim().toLowerCase();
        for (String protectedProc : PROTECTED_PROCESSES) {
            if (target.contains(protectedProc)) {
                return "Error: Refusing to close protected system process '" + appName + "'.";
            }
        }

        try {
            int closedWindows = 0;
            List<HWND> matches = findVisibleWindowsMatching(target);
            for (HWND hwnd : matches) {
                User32.INSTANCE.PostMessage(hwnd, WinUser.WM_CLOSE, new WPARAM(0), new LPARAM(0));
                closedWindows++;
            }
            if (closedWindows > 0) {
                return "Successfully closed " + appName + " (" + closedWindows + " window(s)).";
            }
            return "Error: No visible open window matching '" + appName + "' was found.";
        } catch (Throwable t) {
            return "Error: Could not close '" + appName + "' — " + t.getMessage();
        }
    }

    @Tool("Focuses a target window by title, verifies it actually holds foreground focus, and types text via Robot without clicking coordinates.")
    public String typeTextSafely(
            @P("Substring of the target window title that must receive the text, e.g. 'Notepad', 'Chrome', 'Visual Studio Code'") String targetWindowTitle,
            @P("The text to type into the focused window") String text) {
        if (targetWindowTitle == null || targetWindowTitle.isBlank() || text == null) {
            return "Error: Both target window title and text are required.";
        }

        boolean focused = waitForWindowFocus(targetWindowTitle, 3000);
        if (!focused) {
            return "Error: Could not verify focus on window matching '" + targetWindowTitle
                    + "' within 3 seconds. Aborted typing to prevent sending keystrokes to the wrong window.";
        }

        try {
            Robot robot = new Robot();
            robot.setAutoDelay(15);
            // Clipboard paste types 100% of characters (punctuation, symbols, Unicode, newlines) cleanly and instantaneously
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
            robot.delay(40);
            robot.keyPress(KeyEvent.VK_CONTROL);
            robot.keyPress(KeyEvent.VK_V);
            robot.keyRelease(KeyEvent.VK_V);
            robot.keyRelease(KeyEvent.VK_CONTROL);
            return "Successfully typed " + text.length() + " character(s) into '" + targetWindowTitle + "'.";
        } catch (AWTException e) {
            return "Error: Robot keyboard input unavailable — " + e.getMessage();
        } catch (Exception e) {
            // Fallback to direct key-by-key typing if clipboard is locked
            try {
                Robot robot = new Robot();
                robot.setAutoDelay(12);
                for (int i = 0; i < text.length(); i++) {
                    typeCharacter(robot, text.charAt(i));
                }
                return "Successfully typed " + text.length() + " character(s) into '" + targetWindowTitle + "'.";
            } catch (Exception ex) {
                return "Error: Failed while typing — " + ex.getMessage();
            }
        }
    }

    @Tool("Opens a local file or document in its default desktop application.")
    public String openFile(@P("The absolute path of the file to open") String filePath) {
        if (filePath == null || filePath.isBlank()) {
            return "Error: No file path provided.";
        }
        log.info("[DesktopActionTool] Opening local file: '{}'", filePath);

        try {
            File file = new File(filePath.trim());
            if (!file.exists()) {
                return "Error: File not found: " + filePath;
            }
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                Desktop.getDesktop().open(file);
                return "Successfully opened file: " + file.getName();
            }
            if (executeVerifiedShellStart(file.getAbsolutePath())) {
                return "Successfully opened file: " + file.getName();
            }
            return "Error: Failed to open file: " + file.getName();
        } catch (Exception e) {
            log.error("[DesktopActionTool] Failed to open file '{}': {}", filePath, e.getMessage());
            return "Error: Could not open file — " + e.getMessage();
        }
    }

    @Tool("Returns the current local date, day of week, and time on the user's computer.")
    public String getCurrentDateTime() {
        LocalDateTime now = LocalDateTime.now();
        String formatted = now.format(DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy 'at' hh:mm a"));
        return "Current local date and time: " + formatted;
    }

    // ── Focus & Window Helpers ────────────────────────────────────────────────

    public boolean waitForWindowFocus(String expectedTitleContains, long timeoutMs) {
        if (expectedTitleContains == null || expectedTitleContains.isBlank()) {
            return false;
        }
        String needle = expectedTitleContains.trim().toLowerCase();
        long deadline = System.currentTimeMillis() + Math.max(200, timeoutMs);

        while (System.currentTimeMillis() < deadline) {
            String fgTitle = getForegroundWindowTitle();
            if (fgTitle.toLowerCase().contains(needle)) {
                return true;
            }
            List<HWND> matches = findVisibleWindowsMatching(needle);
            if (!matches.isEmpty()) {
                HWND hwnd = matches.get(0);
                User32.INSTANCE.ShowWindow(hwnd, WinUser.SW_RESTORE);
                User32.INSTANCE.SetForegroundWindow(hwnd);
            }
            try {
                Thread.sleep(60);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return getForegroundWindowTitle().toLowerCase().contains(needle);
    }

    private String controlWindowVisibility(String appName, int showCmd, String actionVerb) {
        log.info("[DesktopActionTool] Window {} requested for: '{}'", actionVerb, appName);
        try {
            if (appName == null || appName.isBlank()
                    || appName.equalsIgnoreCase("active")
                    || appName.equalsIgnoreCase("this")
                    || appName.equalsIgnoreCase("current")) {
                HWND activeHwnd = User32.INSTANCE.GetForegroundWindow();
                if (activeHwnd != null) {
                    User32.INSTANCE.ShowWindow(activeHwnd, showCmd);
                    return "Successfully " + actionVerb + " the active window.";
                }
                return "Error: No active foreground window found.";
            }

            List<HWND> matches = findVisibleWindowsMatching(appName.trim().toLowerCase());
            if (matches.isEmpty()) {
                return "Error: No visible window matching '" + appName + "' was found.";
            }
            for (HWND hwnd : matches) {
                User32.INSTANCE.ShowWindow(hwnd, showCmd);
            }
            return "Successfully " + actionVerb + " " + appName + " (" + matches.size() + " window(s)).";
        } catch (Throwable t) {
            log.error("[DesktopActionTool] Window {} failed: {}", actionVerb, t.getMessage());
            return "Error: Could not " + actionVerb + " '" + appName + "' — " + t.getMessage();
        }
    }

    private List<HWND> findVisibleWindowsMatching(String lowerSubstring) {
        List<HWND> results = new ArrayList<>();
        User32.INSTANCE.EnumWindows((hwnd, data) -> {
            if (!User32.INSTANCE.IsWindowVisible(hwnd)) {
                return true;
            }
            char[] windowText = new char[512];
            int len = User32.INSTANCE.GetWindowText(hwnd, windowText, 512);
            if (len > 0) {
                String title = new String(windowText, 0, len).trim().toLowerCase();
                if (title.contains(lowerSubstring)) {
                    results.add(hwnd);
                }
            }
            return true;
        }, null);
        return results;
    }

    private String getForegroundWindowTitle() {
        try {
            HWND fg = User32.INSTANCE.GetForegroundWindow();
            if (fg == null) {
                return "";
            }
            char[] buf = new char[512];
            int len = User32.INSTANCE.GetWindowText(fg, buf, 512);
            return len > 0 ? new String(buf, 0, len).trim() : "";
        } catch (Throwable t) {
            return "";
        }
    }

    private boolean executeVerifiedShellStart(String target) {
        if (!isLaunchTargetAvailable(target)) {
            log.debug("[DesktopActionTool] Launch target '{}' not found on system; skipping shell start.", target);
            return false;
        }
        return executeVerifiedCommand(List.of("cmd", "/c", "start", "", target));
    }

    private boolean isLaunchTargetAvailable(String target) {
        if (target == null || target.isBlank()) {
            return false;
        }
        String trimmed = target.trim();
        return launchAvailabilityCache.computeIfAbsent(trimmed, this::probeLaunchTarget);
    }

    private boolean probeLaunchTarget(String trimmed) {
        if (trimmed.endsWith(":") || trimmed.contains("://")) {
            String scheme = trimmed.split(":", 2)[0];
            return runProbe("reg", "query", "HKCR\\" + scheme, "/ve");
        }
        if (new File(trimmed).exists()) {
            return true;
        }
        if (runProbe("where.exe", trimmed)) {
            return true;
        }
        String exeName = trimmed.toLowerCase().endsWith(".exe") ? trimmed : trimmed + ".exe";
        if (runProbe("reg", "query", "HKLM\\SOFTWARE\\Microsoft\\Windows\\CurrentVersion\\App Paths\\" + exeName, "/ve")) {
            return true;
        }
        return runProbe("reg", "query", "HKCU\\SOFTWARE\\Microsoft\\Windows\\CurrentVersion\\App Paths\\" + exeName, "/ve");
    }

    private boolean runProbe(String... cmd) {
        try {
            Process proc = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            proc.getInputStream().readAllBytes();
            boolean exited = proc.waitFor(1500, TimeUnit.MILLISECONDS);
            return exited && proc.exitValue() == 0;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    private boolean executeVerifiedCommand(List<String> command) {
        try {
            Process proc = new ProcessBuilder(command).start();
            boolean exited = proc.waitFor(350, TimeUnit.MILLISECONDS);
            if (exited) {
                return proc.exitValue() == 0;
            }
            // Still running cleanly after 350ms (GUI app stayed open)
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (Exception e) {
            log.warn("[DesktopActionTool] Command failed {}: {}", command, e.getMessage());
            return false;
        }
    }

    private List<String> findAppCandidates(String lower) {
        List<String> exact = APP_CANDIDATES.get(lower);
        if (exact != null) {
            return exact;
        }
        return APP_CANDIDATES.entrySet().stream()
                .filter(e -> {
                    String key = e.getKey();
                    if (key.length() <= 2) {
                        return lower.equals(key);
                    }
                    return lower.equals(key)
                            || lower.startsWith(key + " ")
                            || lower.endsWith(" " + key)
                            || lower.contains(" " + key + " ");
                })
                .map(e -> e.getValue())
                .findFirst()
                .orElse(null);
    }

    private String resolveFolderPath(String lower) {
        String home = System.getProperty("user.home");
        return switch (lower) {
            case "downloads", "downloads folder", "download" -> home + "\\Downloads";
            case "documents", "documents folder", "my documents" -> home + "\\Documents";
            case "desktop", "desktop folder" -> home + "\\Desktop";
            case "pictures", "pictures folder", "photos" -> home + "\\Pictures";
            case "videos", "videos folder" -> home + "\\Videos";
            case "music folder" -> home + "\\Music";
            case "home", "home folder", "user folder" -> home;
            default -> null;
        };
    }

    private void typeCharacter(Robot robot, char c) {
        if (c == '\n') {
            robot.keyPress(KeyEvent.VK_ENTER);
            robot.keyRelease(KeyEvent.VK_ENTER);
            return;
        }
        boolean upper = Character.isUpperCase(c);
        int keyCode = KeyEvent.getExtendedKeyCodeForChar(c);
        if (keyCode == KeyEvent.VK_UNDEFINED) {
            return;
        }
        if (upper) {
            robot.keyPress(KeyEvent.VK_SHIFT);
        }
        try {
            robot.keyPress(keyCode);
            robot.keyRelease(keyCode);
        } finally {
            if (upper) {
                robot.keyRelease(KeyEvent.VK_SHIFT);
            }
        }
    }
}
