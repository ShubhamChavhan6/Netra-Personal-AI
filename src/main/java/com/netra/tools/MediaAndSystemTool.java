package com.netra.tools;

import com.sun.jna.Native;
import com.sun.jna.Structure;
import com.sun.jna.platform.win32.BaseTSD;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef;
import com.sun.jna.platform.win32.WinUser;
import com.sun.jna.win32.StdCallLibrary;
import com.sun.management.OperatingSystemMXBean;
import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.function.IntConsumer;

/**
 * MediaAndSystemTool — Smart Windows media, volume, screenshot, and telemetry controls.
 *
 * Uses native Win32 SendInput virtual keys (zero extra browser tabs) and JVM/WMI
 * telemetry to give crisp, synchronous confirmation strings.
 */
public class MediaAndSystemTool {

    private static final Logger log = LoggerFactory.getLogger(MediaAndSystemTool.class);

    static final int VK_VOLUME_MUTE = 0xAD;
    static final int VK_VOLUME_DOWN = 0xAE;
    static final int VK_VOLUME_UP = 0xAF;
    static final int VK_MEDIA_NEXT_TRACK = 0xB0;
    static final int VK_MEDIA_PREV_TRACK = 0xB1;
    static final int VK_MEDIA_STOP = 0xB2;
    static final int VK_MEDIA_PLAY_PAUSE = 0xB3;

    private final IntConsumer virtualKeySender;

    public MediaAndSystemTool() {
        this(null);
    }

    MediaAndSystemTool(IntConsumer virtualKeySender) {
        this.virtualKeySender = virtualKeySender;
    }

    @Tool("Controls media playback across Windows (Spotify, YouTube, VLC, etc.) using native media keys without opening browser tabs. "
            + "Supported actions: 'play', 'pause', 'play_pause', 'next', 'previous', 'stop'.")
    public String controlMedia(@P("Playback action: 'play', 'pause', 'play_pause', 'next', 'previous', or 'stop'") String action) {
        if (action == null || action.isBlank()) {
            return "Error: Specify a media action ('play', 'pause', 'next', 'previous', or 'stop').";
        }
        String key = action.trim().toLowerCase().replace("-", "_").replace(" ", "_");
        int vk;
        String label;

        switch (key) {
            case "play", "pause", "play_pause", "resume", "toggle" -> {
                vk = VK_MEDIA_PLAY_PAUSE;
                label = "toggled play/pause";
            }
            case "next", "next_track", "skip" -> {
                vk = VK_MEDIA_NEXT_TRACK;
                label = "skipped to next track";
            }
            case "previous", "prev", "previous_track", "back" -> {
                vk = VK_MEDIA_PREV_TRACK;
                label = "switched to previous track";
            }
            case "stop" -> {
                vk = VK_MEDIA_STOP;
                label = "stopped media playback";
            }
            default -> {
                return "Error: Unsupported media action '" + action + "'. Use play, pause, next, previous, or stop.";
            }
        }

        try {
            sendVirtualKey(vk);
            log.info("[MediaAndSystemTool] Media action executed: {} (VK=0x{})", label, Integer.toHexString(vk));
            return "Successfully " + label + ".";
        } catch (Throwable t) {
            log.error("[MediaAndSystemTool] Media key dispatch failed: {}", t.getMessage());
            return "Error: Failed to control media — " + t.getMessage();
        }
    }

    @Tool("Adjusts system speaker volume using native Windows volume keys without opening any window. "
            + "Supported actions: 'up', 'down', 'mute', 'unmute'. Optional steps controls intensity (1-20, default 3).")
    public String controlVolume(
            @P("Volume action: 'up', 'down', 'mute', or 'unmute'") String action,
            @P("Number of steps (1-20, optional; defaults to 3)") Integer steps) {
        if (action == null || action.isBlank()) {
            return "Error: Specify a volume action ('up', 'down', 'mute', or 'unmute').";
        }

        String key = action.trim().toLowerCase();
        int repeat = (steps == null || steps < 1) ? 3 : Math.min(steps, 20);

        try {
            switch (key) {
                case "up", "increase", "louder", "raise" -> {
                    for (int i = 0; i < repeat; i++) {
                        sendVirtualKey(VK_VOLUME_UP);
                    }
                    return "Successfully increased volume (" + repeat + " steps).";
                }
                case "down", "decrease", "quieter", "lower" -> {
                    for (int i = 0; i < repeat; i++) {
                        sendVirtualKey(VK_VOLUME_DOWN);
                    }
                    return "Successfully decreased volume (" + repeat + " steps).";
                }
                case "mute", "unmute", "toggle_mute" -> {
                    sendVirtualKey(VK_VOLUME_MUTE);
                    return "Successfully toggled system audio mute.";
                }
                default -> {
                    return "Error: Unsupported volume action '" + action + "'. Use up, down, mute, or unmute.";
                }
            }
        } catch (Throwable t) {
            log.error("[MediaAndSystemTool] Volume control failed: {}", t.getMessage());
            return "Error: Failed to adjust volume — " + t.getMessage();
        }
    }

    @Tool("Captures a live screenshot of the current Windows screen and saves it as a PNG file in the user's Pictures/Screenshots folder.")
    public String takeScreenshot() {
        log.info("[MediaAndSystemTool] Taking screenshot…");
        try {
            BufferedImage img = ScreenVisionTool.captureScreenImage();
            if (ScreenVisionTool.isBlackImage(img)) {
                return "Error: Screen capture returned a blank frame because NETRA is running outside your active desktop session. Launch via run.bat on Windows.";
            }

            Path dir = Path.of(System.getProperty("user.home"), "Pictures", "Screenshots");
            Files.createDirectories(dir);
            String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"));
            File out = dir.resolve("netra_screenshot_" + stamp + ".png").toFile();
            ImageIO.write(img, "png", out);
            log.info("[MediaAndSystemTool] Saved screenshot to {}", out.getAbsolutePath());
            return "Successfully saved screenshot to " + out.getAbsolutePath();
        } catch (Exception e) {
            log.error("[MediaAndSystemTool] Screenshot failed: {}", e.getMessage());
            return "Error: Could not save screenshot — " + e.getMessage();
        }
    }

    @Tool("Checks real-time system status on Windows: CPU usage, available/total RAM memory, and laptop battery percentage/charging state.")
    public String getSystemStatus() {
        try {
            OperatingSystemMXBean osBean =
                    (OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
            double cpuLoad = osBean.getCpuLoad();
            String cpuStr = cpuLoad >= 0 ? String.format("%.0f%%", cpuLoad * 100.0) : "unavailable";

            long totalMemBytes = osBean.getTotalMemorySize();
            long freeMemBytes = osBean.getFreeMemorySize();
            double totalGb = totalMemBytes / (1024.0 * 1024.0 * 1024.0);
            double usedGb = (totalMemBytes - freeMemBytes) / (1024.0 * 1024.0 * 1024.0);

            String batteryStr = queryWindowsBatteryStatus();

            return String.format(
                    "System Status — CPU load: %s, Memory used: %.1f / %.1f GB, Battery: %s.",
                    cpuStr, usedGb, totalGb, batteryStr
            );
        } catch (Exception e) {
            return "Error: Could not query system status — " + e.getMessage();
        }
    }

    @Structure.FieldOrder({"ACLineStatus", "BatteryFlag", "BatteryLifePercent", "SystemStatusFlag", "BatteryLifeTime", "BatteryFullLifeTime"})
    public static class SYSTEM_POWER_STATUS extends Structure {
        public byte ACLineStatus;
        public byte BatteryFlag;
        public byte BatteryLifePercent;
        public byte SystemStatusFlag;
        public int BatteryLifeTime;
        public int BatteryFullLifeTime;
    }

    private interface NativeKernel32 extends StdCallLibrary {
        NativeKernel32 INSTANCE = Native.load("kernel32", NativeKernel32.class);
        boolean GetSystemPowerStatus(SYSTEM_POWER_STATUS result);
    }

    private String queryWindowsBatteryStatus() {
        try {
            SYSTEM_POWER_STATUS status = new SYSTEM_POWER_STATUS();
            if (!NativeKernel32.INSTANCE.GetSystemPowerStatus(status)) {
                return "unavailable";
            }
            if ((status.BatteryFlag & (byte) 128) != 0) {
                return "Desktop / AC power";
            }
            int pct = status.BatteryLifePercent & 0xFF;
            if (pct == 255) {
                return "Desktop / AC power";
            }
            String charging = (status.ACLineStatus == 1) ? "Charging" : "On battery";
            return pct + "% (" + charging + ")";
        } catch (Throwable t) {
            return "unavailable";
        }
    }

    private void sendVirtualKey(int vkCode) {
        if (virtualKeySender != null) {
            virtualKeySender.accept(vkCode);
            return;
        }
        WinUser.INPUT[] inputs = (WinUser.INPUT[]) new WinUser.INPUT().toArray(2);
        configureKeyInput(inputs[0], vkCode, 0);
        configureKeyInput(inputs[1], vkCode, WinUser.KEYBDINPUT.KEYEVENTF_KEYUP);
        User32.INSTANCE.SendInput(new WinDef.DWORD(2), inputs, inputs[0].size());
    }

    private void configureKeyInput(WinUser.INPUT input, int vkCode, int flags) {
        input.type = new WinDef.DWORD(WinUser.INPUT.INPUT_KEYBOARD);
        input.input.setType("ki");
        input.input.ki.wVk = new WinDef.WORD(vkCode);
        input.input.ki.wScan = new WinDef.WORD(0);
        input.input.ki.dwFlags = new WinDef.DWORD(flags);
        input.input.ki.time = new WinDef.DWORD(0);
        input.input.ki.dwExtraInfo = new BaseTSD.ULONG_PTR(0);
    }
}
