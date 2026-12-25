package com.netra.ui;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.platform.win32.WinUser;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.swing.*;
import java.awt.*;
import java.awt.geom.Ellipse2D;
import java.awt.geom.RoundRectangle2D;
import java.util.ArrayList;
import java.util.List;

/**
 * FloatingStatusCapsule — Transparent Side-of-Screen Head-Up Display (HUD).
 *
 * - Anchored to the right edge of the primary monitor (non-intrusive, always on top).
 * - Semi-transparent dark glass surface so content behind it remains visible.
 * - Compact pill in STANDBY; smoothly expands into a translucent message card
 *   showing the full wrapped text the AI agent is speaking.
 */
@Component
public class FloatingStatusCapsule {

    private static final Logger log = LoggerFactory.getLogger(FloatingStatusCapsule.class);

    public enum CapsuleState {
        IDLE(""),
        STANDBY("Ready"),
        LISTENING("Listening..."),
        THINKING("Thinking..."),
        SPEAKING("Speaking..."),
        SLEEPING("Sleeping...");

        private final String label;
        CapsuleState(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }
    }

    private static final int STANDBY_WIDTH = 116;
    private static final int STANDBY_HEIGHT = 30;
    private static final int EXPANDED_WIDTH = 260;
    private static final int EXPANDED_HEIGHT = 44;
    private static final int MESSAGE_WIDTH = 336;
    private static final int MESSAGE_MAX_HEIGHT = 240;
    private static final int RIGHT_MARGIN = 20;
    private static final int TOP_MARGIN = 28;
    private static final int MESSAGE_LINE_HEIGHT = 17;

    @Value("${netra.hud.idle-visible:true}")
    private boolean idleVisible;

    private JWindow window;
    private CapsulePanel panel;
    private Timer animationTimer;

    private volatile CapsuleState currentState = CapsuleState.STANDBY;
    private volatile String customDetail = null;

    private float currentAlpha = 0.72f;
    private float targetAlpha = 0.72f;
    private float currentWidth = STANDBY_WIDTH;
    private float targetWidth = STANDBY_WIDTH;
    private float currentHeight = STANDBY_HEIGHT;
    private float targetHeight = STANDBY_HEIGHT;
    private double animPhase = 0.0;

    @PostConstruct
    public void init() {
        if (GraphicsEnvironment.isHeadless()) {
            log.info("[StatusCapsule] Headless environment detected. Floating capsule disabled.");
            return;
        }
        SwingUtilities.invokeLater(this::createAndShowGui);
    }

    private void createAndShowGui() {
        try {
            window = new JWindow();
            window.setAlwaysOnTop(true);
            window.setFocusableWindowState(false);
            window.setFocusable(false);
            window.setBackground(new Color(0, 0, 0, 0));

            panel = new CapsulePanel();
            panel.setPreferredSize(new Dimension(STANDBY_WIDTH, STANDBY_HEIGHT));
            window.setContentPane(panel);
            window.setSize(STANDBY_WIDTH, STANDBY_HEIGHT);

            reposition();

            // 40 FPS animation loop (25ms tick)
            animationTimer = new Timer(25, e -> onAnimationTick());
            animationTimer.start();

            if (idleVisible) {
                this.currentState = CapsuleState.STANDBY;
                this.currentAlpha = 0.72f;
                this.targetAlpha = 0.72f;
                window.setVisible(true);
                applyTopMost();
                log.info("[StatusCapsule] Transparent side HUD initialized in Standby mode.");
            } else {
                this.currentState = CapsuleState.IDLE;
                this.currentAlpha = 0.0f;
                this.targetAlpha = 0.0f;
                window.setVisible(false);
                log.info("[StatusCapsule] Transparent side HUD initialized in hidden Idle mode.");
            }
        } catch (Exception e) {
            log.warn("[StatusCapsule] Could not initialize floating HUD window: {}", e.getMessage(), e);
        }
    }

    @PreDestroy
    public void dispose() {
        if (animationTimer != null) {
            animationTimer.stop();
        }
        if (window != null) {
            SwingUtilities.invokeLater(() -> {
                window.setVisible(false);
                window.dispose();
            });
        }
    }

    public void setState(CapsuleState state) {
        setState(state, null);
    }

    public void setState(CapsuleState state, String detail) {
        if (window == null) {
            log.debug("[StatusCapsule] Window not ready, queued state: {}", state);
            return;
        }

        SwingUtilities.invokeLater(() -> {
            this.currentState = state;
            this.customDetail = (detail != null && !detail.isBlank()) ? stripMarkdown(detail) : null;

            if (state == CapsuleState.IDLE) {
                if (idleVisible) {
                    this.currentState = CapsuleState.STANDBY;
                    this.customDetail = null;
                    this.targetAlpha = 0.72f;
                    this.targetWidth = STANDBY_WIDTH;
                    this.targetHeight = STANDBY_HEIGHT;
                    if (!window.isVisible()) {
                        window.setVisible(true);
                    }
                    applyTopMost();
                } else {
                    this.targetAlpha = 0.0f;
                }
            } else if (state == CapsuleState.STANDBY) {
                this.targetAlpha = 0.72f;
                this.targetWidth = STANDBY_WIDTH;
                this.targetHeight = STANDBY_HEIGHT;
                if (idleVisible && !window.isVisible()) {
                    window.setVisible(true);
                }
                applyTopMost();
            } else if (shouldShowMessageCard(state, this.customDetail)) {
                this.targetAlpha = 0.96f;
                this.targetWidth = MESSAGE_WIDTH;
                this.targetHeight = computeMessageCardHeight(this.customDetail);
                if (!window.isVisible()) {
                    window.setVisible(true);
                }
                applyTopMost();
            } else {
                this.targetAlpha = 0.92f;
                this.targetWidth = EXPANDED_WIDTH;
                this.targetHeight = EXPANDED_HEIGHT;
                if (!window.isVisible()) {
                    window.setVisible(true);
                }
                applyTopMost();
            }

            if (animationTimer != null && !animationTimer.isRunning()) {
                animationTimer.start();
            }
        });
    }

    public void setDetailText(String detail) {
        SwingUtilities.invokeLater(() -> {
            this.customDetail = (detail != null && !detail.isBlank()) ? stripMarkdown(detail) : null;
            if (shouldShowMessageCard(this.currentState, this.customDetail)) {
                this.targetWidth = MESSAGE_WIDTH;
                this.targetHeight = computeMessageCardHeight(this.customDetail);
            }
            if (panel != null) {
                panel.repaint();
            }
        });
    }

    private boolean shouldShowMessageCard(CapsuleState state, String detail) {
        if (detail == null || detail.isBlank()) {
            return false;
        }
        return state == CapsuleState.SPEAKING || detail.length() > 26;
    }

    private int computeMessageCardHeight(String text) {
        if (panel == null || text == null || text.isBlank()) {
            return EXPANDED_HEIGHT;
        }
        FontMetrics fm = panel.getFontMetrics(CapsulePanel.MESSAGE_FONT);
        int textWidth = MESSAGE_WIDTH - 32;
        List<String> lines = wrapText(text, fm, textWidth, 10);
        int headerHeight = 36;
        int bottomPad = 14;
        return Math.min(MESSAGE_MAX_HEIGHT, headerHeight + (lines.size() * MESSAGE_LINE_HEIGHT) + bottomPad);
    }

    private void onAnimationTick() {
        animPhase += 0.09;
        if (animPhase > Math.PI * 2) {
            animPhase -= Math.PI * 2;
        }

        boolean sizeChanged = false;
        if (Math.abs(currentWidth - targetWidth) > 1.0f) {
            currentWidth += (targetWidth - currentWidth) * 0.24f;
            sizeChanged = true;
        } else if (currentWidth != targetWidth) {
            currentWidth = targetWidth;
            sizeChanged = true;
        }

        if (Math.abs(currentHeight - targetHeight) > 1.0f) {
            currentHeight += (targetHeight - currentHeight) * 0.24f;
            sizeChanged = true;
        } else if (currentHeight != targetHeight) {
            currentHeight = targetHeight;
            sizeChanged = true;
        }

        if (sizeChanged && window != null) {
            window.setSize(Math.round(currentWidth), Math.round(currentHeight));
            reposition();
        }

        if (Math.abs(currentAlpha - targetAlpha) > 0.02f) {
            if (currentAlpha < targetAlpha) {
                currentAlpha = Math.min(1.0f, currentAlpha + 0.12f);
            } else {
                currentAlpha = Math.max(0.0f, currentAlpha - 0.08f);
            }
        } else {
            currentAlpha = targetAlpha;
            if (currentAlpha <= 0.0f && targetAlpha <= 0.0f) {
                if (window != null && window.isVisible()) {
                    window.setVisible(false);
                }
                animationTimer.stop();
            }
        }

        if (panel != null) {
            panel.repaint();
        }
    }

    private void reposition() {
        try {
            GraphicsEnvironment ge = GraphicsEnvironment.getLocalGraphicsEnvironment();
            GraphicsDevice gd = ge.getDefaultScreenDevice();
            GraphicsConfiguration gc = gd.getDefaultConfiguration();
            Rectangle bounds = gc.getBounds();
            Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(gc);

            int w = Math.round(currentWidth);
            // Anchored cleanly to the RIGHT SIDE of the screen
            int x = bounds.x + bounds.width - insets.right - w - RIGHT_MARGIN;
            int y = bounds.y + insets.top + TOP_MARGIN;

            window.setLocation(x, y);
        } catch (Exception e) {
            log.warn("[StatusCapsule] Reposition error: {}", e.getMessage());
        }
    }

    private static final HWND HWND_TOPMOST = new HWND(Pointer.createConstant(-1));

    private void applyTopMost() {
        try {
            if (window != null && window.isVisible()) {
                window.setAlwaysOnTop(true);
                window.toFront();
                try {
                    HWND hwnd = new HWND(Native.getWindowPointer(window));
                    User32.INSTANCE.SetWindowPos(
                            hwnd,
                            HWND_TOPMOST,
                            window.getX(),
                            window.getY(),
                            window.getWidth(),
                            window.getHeight(),
                            WinUser.SWP_NOACTIVATE | WinUser.SWP_SHOWWINDOW
                    );
                } catch (Throwable ignored) {
                }
            }
        } catch (Exception ignored) {
        }
    }

    private static String stripMarkdown(String text) {
        return text.replaceAll("```[\\s\\S]*?```", " ")
                .replaceAll("`([^`]+)`", "$1")
                .replaceAll("[*_~#]", "")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private static List<String> wrapText(String text, FontMetrics fm, int maxWidth, int maxLines) {
        List<String> lines = new ArrayList<>();
        String[] words = text.split("\\s+");
        StringBuilder current = new StringBuilder();
        for (String word : words) {
            if (word.isEmpty()) continue;
            String candidate = current.isEmpty() ? word : current + " " + word;
            if (fm.stringWidth(candidate) <= maxWidth) {
                current.setLength(0);
                current.append(candidate);
            } else {
                if (!current.isEmpty()) {
                    lines.add(current.toString());
                    if (lines.size() >= maxLines) {
                        String last = lines.get(lines.size() - 1);
                        while (last.length() > 3 && fm.stringWidth(last + "...") > maxWidth) {
                            last = last.substring(0, last.length() - 1);
                        }
                        lines.set(lines.size() - 1, last + "...");
                        return lines;
                    }
                }
                current.setLength(0);
                current.append(word);
            }
        }
        if (!current.isEmpty() && lines.size() < maxLines) {
            lines.add(current.toString());
        }
        return lines;
    }

    // ── Transparent Frosted-Glass Side Panel ─────────────────────────────────

    private class CapsulePanel extends JPanel {

        static final Font MESSAGE_FONT = new Font("Segoe UI", Font.PLAIN, 12);

        public CapsulePanel() {
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (currentAlpha <= 0.01f) return;

            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB);
            g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);

            int w = getWidth();
            int h = getHeight();
            boolean cardMode = shouldShowMessageCard(currentState, customDetail) && h > EXPANDED_HEIGHT + 4;
            int arc = cardMode ? 20 : h;

            RoundRectangle2D shape = new RoundRectangle2D.Float(1, 1, w - 2, h - 2, arc, arc);

            // 1. Translucent slate-indigo glass background (lets content behind shine through)
            int bgAlphaTop = Math.min(255, Math.max(0, (int) (140 * currentAlpha)));
            int bgAlphaBottom = Math.min(255, Math.max(0, (int) (118 * currentAlpha)));
            GradientPaint bgGradient = new GradientPaint(
                    0, 0, new Color(15, 20, 36, bgAlphaTop),
                    0, h, new Color(9, 12, 24, bgAlphaBottom)
            );
            g2.setPaint(bgGradient);
            g2.fill(shape);

            // 2. Subtle frosted top sheen
            int glassAlpha = Math.min(255, Math.max(0, (int) (34 * currentAlpha)));
            GradientPaint glassGradient = new GradientPaint(
                    0, 1, new Color(255, 255, 255, glassAlpha),
                    0, Math.min(h * 0.5f, 36f), new Color(255, 255, 255, 0)
            );
            g2.setPaint(glassGradient);
            g2.fill(shape);

            // 3. Crisp luminous glass rim stroke
            Color accentColor = getActiveStateColor(currentState);
            int rimAlpha = Math.min(255, Math.max(0, (int) (currentState == CapsuleState.STANDBY ? 80 * currentAlpha : 155 * currentAlpha)));
            Color rimColor = new Color(
                    (130 + accentColor.getRed()) / 2,
                    (150 + accentColor.getGreen()) / 2,
                    (175 + accentColor.getBlue()) / 2,
                    rimAlpha
            );
            g2.setColor(rimColor);
            g2.setStroke(new BasicStroke(1.25f));
            g2.draw(shape);

            // 4. Status indicator & typography
            int headerCenterY = cardMode ? 20 : (h / 2);
            drawStatusOrb(g2, headerCenterY);
            drawHeader(g2, headerCenterY, cardMode);

            if (cardMode && customDetail != null && !customDetail.isBlank()) {
                drawMessageBody(g2, w, h);
            }

            g2.dispose();
        }

        private void drawSpeakingWaveform(Graphics2D g2, Color baseColor, int centerY) {
            float startX = 14.0f;
            float barWidth = 2.4f;
            float barGap = 2.8f;
            int baseAlpha = Math.min(255, (int) (245 * currentAlpha));

            g2.setColor(new Color(baseColor.getRed(), baseColor.getGreen(), baseColor.getBlue(), baseAlpha));
            for (int i = 0; i < 4; i++) {
                double phaseOffset = i * 0.9;
                double wave = Math.abs(Math.sin(animPhase * 2.2 + phaseOffset));
                float barHeight = (float) (5.0 + wave * 11.0);
                float x = startX + i * (barWidth + barGap);
                float y = centerY - barHeight / 2.0f;
                g2.fill(new RoundRectangle2D.Float(x, y, barWidth, barHeight, barWidth, barWidth));
            }
        }

        private void drawStatusOrb(Graphics2D g2, int centerY) {
            Color baseColor = getActiveStateColor(currentState);
            if (currentState == CapsuleState.SPEAKING) {
                drawSpeakingWaveform(g2, baseColor, centerY);
                return;
            }

            double pulse = Math.sin(animPhase);
            float orbCenterX = currentState == CapsuleState.STANDBY ? 18.0f : 20.0f;
            float haloRadius;
            int haloBaseAlpha;

            switch (currentState) {
                case LISTENING -> {
                    haloRadius = (float) (8.0 + pulse * 2.8);
                    haloBaseAlpha = (int) ((70 + pulse * 25) * currentAlpha);
                }
                case THINKING -> {
                    double fastPulse = Math.sin(animPhase * 2.5);
                    haloRadius = (float) (7.5 + fastPulse * 2.5);
                    haloBaseAlpha = (int) ((75 + fastPulse * 28) * currentAlpha);
                }
                case SLEEPING -> {
                    haloRadius = 6.8f;
                    haloBaseAlpha = (int) (45 * currentAlpha);
                }
                default -> {
                    haloRadius = (float) (5.2 + pulse * 1.4);
                    haloBaseAlpha = (int) ((45 + pulse * 15) * currentAlpha);
                }
            }

            g2.setColor(new Color(baseColor.getRed(), baseColor.getGreen(), baseColor.getBlue(), Math.min(255, Math.max(0, haloBaseAlpha))));
            g2.fill(new Ellipse2D.Float(orbCenterX - haloRadius, centerY - haloRadius, haloRadius * 2, haloRadius * 2));

            float coreRadius = currentState == CapsuleState.STANDBY ? 3.5f : 4.6f;
            g2.setColor(new Color(baseColor.getRed(), baseColor.getGreen(), baseColor.getBlue(), Math.min(255, (int) (245 * currentAlpha))));
            g2.fill(new Ellipse2D.Float(orbCenterX - coreRadius, centerY - coreRadius, coreRadius * 2, coreRadius * 2));

            g2.setColor(new Color(255, 255, 255, Math.min(255, (int) (190 * currentAlpha))));
            g2.fill(new Ellipse2D.Float(orbCenterX - 1.4f, centerY - 2.0f, 1.9f, 1.4f));
        }

        private void drawHeader(Graphics2D g2, int centerY, boolean cardMode) {
            float textStartX = currentState == CapsuleState.STANDBY ? 32.0f : 38.0f;
            int textY = centerY + 4;

            Font brandFont = new Font("Segoe UI", Font.BOLD, currentState == CapsuleState.STANDBY ? 11 : 12);
            g2.setFont(brandFont);
            g2.setColor(new Color(255, 255, 255, Math.min(255, (int) (245 * currentAlpha))));
            g2.drawString("NETRA", textStartX, textY);

            if (currentState == CapsuleState.STANDBY) {
                return;
            }

            FontMetrics fm = g2.getFontMetrics();
            int brandWidth = fm.stringWidth("NETRA");

            g2.setColor(new Color(180, 195, 215, Math.min(255, (int) (140 * currentAlpha))));
            g2.drawString(" • ", textStartX + brandWidth, textY);
            int sepWidth = fm.stringWidth(" • ");

            String labelText = cardMode
                    ? currentState.getLabel()
                    : (customDetail != null && !customDetail.isBlank() ? customDetail : currentState.getLabel());
            Color accentColor = getActiveStateColor(currentState);
            g2.setFont(new Font("Segoe UI", Font.BOLD, 11));
            FontMetrics labelFm = g2.getFontMetrics();
            int labelStartX = Math.round(textStartX) + brandWidth + sepWidth;
            int maxLabelWidth = Math.max(20, getWidth() - labelStartX - 14);
            if (labelFm.stringWidth(labelText) > maxLabelWidth) {
                while (labelText.length() > 1 && labelFm.stringWidth(labelText + "...") > maxLabelWidth) {
                    labelText = labelText.substring(0, labelText.length() - 1);
                }
                labelText = labelText + "...";
            }
            g2.setColor(new Color(accentColor.getRed(), accentColor.getGreen(), accentColor.getBlue(), Math.min(255, (int) (240 * currentAlpha))));
            g2.drawString(labelText, labelStartX, textY);
        }

        private void drawMessageBody(Graphics2D g2, int w, int h) {
            g2.setFont(MESSAGE_FONT);
            FontMetrics fm = g2.getFontMetrics();
            int maxWidth = Math.max(40, w - 32);
            int maxLines = Math.max(1, (h - 46) / MESSAGE_LINE_HEIGHT);
            List<String> lines = wrapText(customDetail, fm, maxWidth, maxLines);

            // Subtle divider line under header
            g2.setColor(new Color(255, 255, 255, Math.min(255, (int) (32 * currentAlpha))));
            g2.drawLine(14, 34, w - 14, 34);

            g2.setColor(new Color(245, 249, 255, Math.min(255, (int) (248 * currentAlpha))));
            int y = 52;
            for (String line : lines) {
                g2.drawString(line, 16, y);
                y += MESSAGE_LINE_HEIGHT;
            }
        }

        private Color getActiveStateColor(CapsuleState state) {
            return switch (state) {
                case LISTENING -> new Color(34, 211, 238);  // #22D3EE Electric Cyan
                case THINKING  -> new Color(251, 191, 36);  // #FBBF24 Warm Amber
                case SPEAKING  -> new Color(52, 211, 153);  // #34D399 Soft Emerald
                case SLEEPING  -> new Color(167, 139, 250); // #A78BFA Soft Violet
                default        -> new Color(34, 211, 238);
            };
        }
    }
}
