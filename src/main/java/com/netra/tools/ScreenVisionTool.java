package com.netra.tools;

import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.data.message.ImageContent;
import dev.langchain4j.data.message.TextContent;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatLanguageModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.Base64;
import java.util.List;
import javax.imageio.ImageIO;

/**
 * ScreenVisionTool — NETRA's eyes.
 *
 * Uses java.awt.Robot to capture the full display into RAM as a JPEG
 * byte array (zero disk writes), then issues a direct Gemini Vision
 * API call with the inline image, and returns the rich text analysis
 * back to the main LangChain4j agent.
 *
 * Design rationale: tool results in LangChain4j are plain text, so we
 * cannot pass raw base64 through the @Tool return value and expect the
 * outer model to "see" it. Instead, we do the multimodal inference
 * inside the tool itself — the outer agent receives a fully analyzed
 * description it can reason over and incorporate into its reply.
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
}
