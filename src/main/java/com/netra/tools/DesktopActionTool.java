package com.netra.tools;

import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.agent.tool.P;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.Desktop;
import java.net.URI;
import java.util.Map;

/**
 * DesktopActionTool — NETRA's actuator.
 *
 * Provides two capabilities:
 *   1. openUrl()    → Opens any HTTP/HTTPS URL in the system default browser.
 *   2. launchApp()  → Starts an installed application using ProcessBuilder.
 *
 * Windows-first implementation: uses the "start" shell command via
 * cmd.exe for maximum compatibility. Falls back to java.awt.Desktop
 * for cross-platform URL launching.
 *
 * Safety: only whitelisted application names are accepted for
 * launchApp() to prevent arbitrary shell execution.
 */
public class DesktopActionTool {

    private static final Logger log = LoggerFactory.getLogger(DesktopActionTool.class);

    /**
     * Maps friendly application names to their Windows executable commands.
     * Add more entries here as your personal workflow grows.
     */
    private static final Map<String, String[]> APP_REGISTRY = Map.ofEntries(
        Map.entry("intellij",       new String[]{"cmd", "/c", "start", "idea64.exe"}),
        Map.entry("intellij idea",  new String[]{"cmd", "/c", "start", "idea64.exe"}),
        Map.entry("vscode",         new String[]{"cmd", "/c", "start", "code"}),
        Map.entry("vs code",        new String[]{"cmd", "/c", "start", "code"}),
        Map.entry("visual studio code", new String[]{"cmd", "/c", "start", "code"}),
        Map.entry("notepad",        new String[]{"notepad.exe"}),
        Map.entry("notepad++",      new String[]{"cmd", "/c", "start", "notepad++.exe"}),
        Map.entry("terminal",       new String[]{"cmd", "/c", "start", "wt.exe"}),
        Map.entry("windows terminal", new String[]{"cmd", "/c", "start", "wt.exe"}),
        Map.entry("powershell",     new String[]{"cmd", "/c", "start", "powershell.exe"}),
        Map.entry("cmd",            new String[]{"cmd", "/c", "start", "cmd.exe"}),
        Map.entry("file explorer",  new String[]{"explorer.exe"}),
        Map.entry("explorer",       new String[]{"explorer.exe"}),
        Map.entry("calculator",     new String[]{"calc.exe"}),
        Map.entry("chrome",         new String[]{"cmd", "/c", "start", "chrome.exe"}),
        Map.entry("firefox",        new String[]{"cmd", "/c", "start", "firefox.exe"}),
        Map.entry("edge",           new String[]{"cmd", "/c", "start", "msedge.exe"}),
        Map.entry("spotify",        new String[]{"cmd", "/c", "start", "spotify.exe"}),
        Map.entry("slack",          new String[]{"cmd", "/c", "start", "slack.exe"}),
        Map.entry("discord",        new String[]{"cmd", "/c", "start", "discord.exe"}),
        Map.entry("postman",        new String[]{"cmd", "/c", "start", "Postman.exe"}),
        Map.entry("docker",         new String[]{"cmd", "/c", "start", "Docker Desktop.exe"})
    );

    /**
     * Opens a URL in the system default browser.
     *
     * @param url  The full URL to open (must start with http:// or https://).
     * @return     Confirmation or error message.
     */
    @Tool("Opens a URL in the user's default web browser. "
            + "Use this when the user asks to open a website or web link.")
    public String openUrl(@P("The full URL to open, including https://") String url) {
        log.info("[DesktopActionTool] Opening URL: {}", url);

        // Validate URL starts with http
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            url = "https://" + url;
        }

        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(new URI(url));
                log.info("[DesktopActionTool] Opened '{}' in default browser.", url);
                return "Opened " + url + " in your default browser.";
            } else {
                // Fallback: Windows "start" command
                new ProcessBuilder("cmd", "/c", "start", url).start();
                return "Opened " + url + " via Windows shell.";
            }
        } catch (Exception e) {
            log.error("[DesktopActionTool] Failed to open URL '{}': {}", url, e.getMessage());
            return "ERROR: Could not open URL — " + e.getMessage();
        }
    }

    /**
     * Launches an installed desktop application by its friendly name.
     *
     * @param appName  The application name (e.g. "IntelliJ", "VS Code", "Spotify").
     * @return         Confirmation or error message.
     */
    @Tool("Launches an installed desktop application by name. "
            + "Use this when the user asks to 'open', 'launch', or 'start' an application. "
            + "Supported apps include: IntelliJ, VS Code, Chrome, Firefox, Spotify, Discord, "
            + "Postman, Docker, Windows Terminal, PowerShell, Notepad, Calculator.")
    public String launchApp(@P("The application name to launch, e.g. 'IntelliJ', 'Chrome', 'Spotify'") String appName) {
        log.info("[DesktopActionTool] Attempting to launch: '{}'", appName);

        String key = appName.trim().toLowerCase();
        String[] command = APP_REGISTRY.get(key);

        if (command == null) {
            // Try partial match
            command = APP_REGISTRY.entrySet().stream()
                    .filter(e -> e.getKey().contains(key) || key.contains(e.getKey()))
                    .map(Map.Entry::getValue)
                    .findFirst()
                    .orElse(null);
        }

        if (command == null) {
            return String.format(
                "'%s' is not in NETRA's application registry. "
                + "Registered apps: %s. "
                + "You can add it to DesktopActionTool.APP_REGISTRY.",
                appName, String.join(", ", APP_REGISTRY.keySet())
            );
        }

        try {
            new ProcessBuilder(command)
                    .inheritIO()
                    .start();
            log.info("[DesktopActionTool] Launched '{}'.", appName);
            return "Launched " + appName + " successfully.";
        } catch (Exception e) {
            log.error("[DesktopActionTool] Failed to launch '{}': {}", appName, e.getMessage());
            return "ERROR: Could not launch " + appName + " — " + e.getMessage()
                    + ". Make sure the application is installed and on your system PATH.";
        }
    }
}
