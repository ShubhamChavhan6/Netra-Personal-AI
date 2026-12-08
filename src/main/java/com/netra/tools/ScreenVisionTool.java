package com.netra.tools;

import com.sun.jna.Memory;
import com.sun.jna.platform.win32.GDI32;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef;
import com.sun.jna.platform.win32.WinGDI;
import com.sun.jna.platform.win32.WinNT;
import com.sun.jna.platform.win32.WinUser;
import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.data.message.ImageContent;
import dev.langchain4j.data.message.TextContent;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatLanguageModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.Base64;
import java.util.List;

/**
 * ScreenVisionTool — NETRA's eyes.
 *
 * Uses java.awt.Robot to capture the full display into RAM as a JPEG
 * byte array (zero disk writes), with a native Win32 GDI BitBlt fallback,
 * then issues a direct Gemini Vision API call with the inline image.
 */
public class ScreenVisionTool {

    private static final Logger log = LoggerFactory.getLogger(ScreenVisionTool.class);

    private static final String VISION_PROMPT =
            "You are analyzing a live screenshot from the user's computer. " +
            "Describe in thorough detail everything you see: " +
            "open windows and applications, visible code or text, errors or warnings, " +
            "UI elements, file names, and any other relevant content. " +
            "Be specific and structured — use sections if there are multiple areas of interest.";

    /** Injected Gemini model — same bean as the main agent, reused for vision. */
    private final ChatLanguageModel visionModel;

    public ScreenVisionTool(ChatLanguageModel visionModel) {
        this.visionModel = visionModel;
    }

    /**
     * Captures the screen and returns a detailed AI-generated description.
     * The main NETRA agent receives this text and incorporates it into its reply.
     *
     * @return Plain-text analysis of the current screen contents.
     */
    @Tool("Captures the user's entire screen, analyzes it with Gemini Vision, and returns a " +
          "detailed description of everything visible. Call this whenever the user asks you to " +
          "'look at', 'see', 'check', 'read', 'analyze', or 'what is on' their screen.")
    public String captureAndAnalyzeScreen() {
        log.info("[ScreenVisionTool] Capturing screen — zero disk writes.");
        try {
            // ── Step 1: Capture display into RAM ────────────────────────────
            Rectangle screenBounds = new Rectangle(Toolkit.getDefaultToolkit().getScreenSize());
            Robot robot = new Robot();
            BufferedImage screenshot = robot.createScreenCapture(screenBounds);

            // If Java Robot capture returned black (D3D or DPI issue), fall back to native Win32 GDI BitBlt
            if (isBlackImage(screenshot)) {
                log.info("[ScreenVisionTool] Robot capture was black. Falling back to native Win32 BitBlt capture…");
                BufferedImage gdiShot = captureViaWin32BitBlt();
                if (gdiShot != null && !isBlackImage(gdiShot)) {
                    screenshot = gdiShot;
                }
            }

            if (isBlackImage(screenshot)) {
                log.warn("[ScreenVisionTool] Screen capture produced a solid-black frame (isolated desktop session?).");
                return "ERROR: Screen capture returned a blank frame because NETRA does not currently have access to your live Windows desktop session. Please launch NETRA directly by double-clicking run.bat on your computer so it can see your active screen.";
            }

            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            ImageIO.write(screenshot, "jpg", baos);
            byte[] imageBytes = baos.toByteArray();
            String base64 = Base64.getEncoder().encodeToString(imageBytes);
            log.info("[ScreenVisionTool] Captured {} bytes. Sending to Gemini Vision…", imageBytes.length);

            // ── Step 2: Build multimodal message (inline base64 JPEG) ───────
            UserMessage visionMessage = UserMessage.from(
                ImageContent.from(base64, "image/jpeg"),
                TextContent.from(VISION_PROMPT)
            );

            // ── Step 3: Direct Gemini Vision inference ───────────────────────
            String analysis = visionModel.generate(List.of(visionMessage)).content().text();
            log.info("[ScreenVisionTool] Vision analysis complete ({} chars).", analysis.length());

            return "**Screen Analysis:**\n\n" + analysis;

        } catch (AWTException e) {
            log.error("[ScreenVisionTool] Robot init failed (headless env?): {}", e.getMessage());
            return "ERROR: Cannot capture screen — the system may be headless. Details: " + e.getMessage();
        } catch (Exception e) {
            log.error("[ScreenVisionTool] Capture/analysis failed.", e);
            return "ERROR: Screen vision failed — " + e.getMessage();
        }
    }

    private BufferedImage captureViaWin32BitBlt() {
        WinDef.HDC hdcScreen = null;
        WinDef.HDC hdcMem = null;
        WinDef.HBITMAP hBitmap = null;
        WinNT.HANDLE oldObj = null;
        try {
            int w = User32.INSTANCE.GetSystemMetrics(WinUser.SM_CXSCREEN);
            int h = User32.INSTANCE.GetSystemMetrics(WinUser.SM_CYSCREEN);
            if (w <= 0 || h <= 0) {
                return null;
            }
            hdcScreen = User32.INSTANCE.GetDC(null);
            if (hdcScreen == null) {
                return null;
            }
            hdcMem = GDI32.INSTANCE.CreateCompatibleDC(hdcScreen);
            hBitmap = GDI32.INSTANCE.CreateCompatibleBitmap(hdcScreen, w, h);
            oldObj = GDI32.INSTANCE.SelectObject(hdcMem, hBitmap);

            boolean ok = GDI32.INSTANCE.BitBlt(hdcMem, 0, 0, w, h, hdcScreen, 0, 0, GDI32.SRCCOPY);
            if (!ok) {
                log.warn("[ScreenVisionTool] Win32 BitBlt returned false (desktop session may be isolated).");
                return null;
            }

            WinGDI.BITMAPINFO bmi = new WinGDI.BITMAPINFO();
            bmi.bmiHeader.biWidth = w;
            bmi.bmiHeader.biHeight = -h; // top-down DIB
            bmi.bmiHeader.biPlanes = 1;
            bmi.bmiHeader.biBitCount = 32;
            bmi.bmiHeader.biCompression = WinGDI.BI_RGB;

            Memory buffer = new Memory((long) w * h * 4);
            GDI32.INSTANCE.GetDIBits(hdcMem, hBitmap, 0, h, buffer, bmi, WinGDI.DIB_RGB_COLORS);
            int[] pixels = buffer.getIntArray(0, w * h);
            BufferedImage bi = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            bi.setRGB(0, 0, w, h, pixels, 0, w);
            return bi;
        } catch (Throwable t) {
            log.warn("[ScreenVisionTool] Win32 BitBlt fallback error: {}", t.getMessage());
            return null;
        } finally {
            if (hdcMem != null && oldObj != null) {
                GDI32.INSTANCE.SelectObject(hdcMem, oldObj);
            }
            if (hBitmap != null) {
                GDI32.INSTANCE.DeleteObject(hBitmap);
            }
            if (hdcMem != null) {
                GDI32.INSTANCE.DeleteDC(hdcMem);
            }
            if (hdcScreen != null) {
                User32.INSTANCE.ReleaseDC(null, hdcScreen);
            }
        }
    }

    private boolean isBlackImage(BufferedImage img) {
        if (img == null) return true;
        int w = img.getWidth();
        int h = img.getHeight();
        for (int i = 1; i <= 5; i++) {
            for (int j = 1; j <= 5; j++) {
                int rgb = img.getRGB((w * i) / 6, (h * j) / 6);
                if ((rgb & 0x00FFFFFF) != 0) {
                    return false;
                }
            }
        }
        return true;
    }
}
