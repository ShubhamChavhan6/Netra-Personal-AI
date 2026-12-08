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

/**
 * FloatingStatusCapsule — Native Windows Non-Intrusive Head-Up Display (HUD).
 *
 * Characteristics:
 * - Centered at the top of the primary monitor (Dynamic Island style, y = 32).
 * - Zero Window Chrome: No title bar, borders, taskbar icon, or focus-stealing.
 * - Always On Top: Enforced via native Win32 HWND_TOPMOST (stays above full-screen and maximized apps).
 * - Multi-State Presentation:
 *     * STANDBY: Compact sleek pill (120x28px) with calm breathing cyan dot, showing NETRA is alive.
 *     * ACTIVE: Expands smoothly to 240x44px for LISTENING, THINKING, SPEAKING, with dynamic glows and waveforms.
 * - Live dynamic action text ("Opening Chrome...", "Searching Web...").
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

    private static final int EXPANDED_WIDTH = 240;
    private static final int EXPANDED_HEIGHT = 44;
    private static final int STANDBY_WIDTH = 120;
    private static final int STANDBY_HEIGHT = 28;

    @Value("${netra.hud.idle-visible:true}")
    private boolean idleVisible;

    private JWindow window;
    private CapsulePanel panel;
    private Timer animationTimer;

    private volatile CapsuleState currentState = CapsuleState.STANDBY;
    private volatile String customDetail = null;

    private float currentAlpha = 0.85f;
    private float targetAlpha = 0.85f;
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
                this.currentAlpha = 0.85f;
                this.targetAlpha = 0.85f;
                window.setVisible(true);
                applyTopMost();
                log.info("[StatusCapsule] Floating HUD initialized in persistent Standby mode.");
            } else {
                this.currentState = CapsuleState.IDLE;
                this.currentAlpha = 0.0f;
                this.targetAlpha = 0.0f;
                window.setVisible(false);
                log.info("[StatusCapsule] Floating HUD initialized in hidden Idle mode.");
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

    /**
     * Updates the active visual state of the floating capsule.
     */
    public void setState(CapsuleState state) {
        setState(state, null);
    }

    /**
     * Updates the visual state and custom action detail (e.g. "Opening Chrome...").
     */
    public void setState(CapsuleState state, String detail) {
        if (window == null) {
            log.debug("[StatusCapsule] Window not ready, queued state: {}", state);
            return;
        }

        SwingUtilities.invokeLater(() -> {
            this.currentState = state;
            this.customDetail = detail;
            log.info("[StatusCapsule] Transitioning HUD state -> {} [{}] (window visible: {})",
                    state, detail != null ? detail : state.getLabel(), window.isVisible());

            if (state == CapsuleState.IDLE) {
                if (idleVisible) {
                    // Fall back to compact persistent Standby pill
                    this.currentState = CapsuleState.STANDBY;
                    this.targetAlpha = 0.85f;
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
                this.targetAlpha = 0.85f;
                this.targetWidth = STANDBY_WIDTH;
                this.targetHeight = STANDBY_HEIGHT;
                if (idleVisible && !window.isVisible()) {
                    window.setVisible(true);
                }
                applyTopMost();
            } else {
                // Active expanded state (LISTENING, THINKING, SPEAKING, SLEEPING)
                this.currentAlpha = 1.0f;
                this.targetAlpha = 1.0f;
                this.targetWidth = EXPANDED_WIDTH;
                this.targetHeight = EXPANDED_HEIGHT;

                if (!window.isVisible()) {
                    window.setVisible(true);
                }
                applyTopMost();
            }

            if (!animationTimer.isRunning()) {
                animationTimer.start();
            }
        });
    }

    /**
     * Sets live action detail text on the fly without changing state.
     */
    public void setDetailText(String detail) {
        SwingUtilities.invokeLater(() -> {
            this.customDetail = detail;
            if (panel != null) {
                panel.repaint();
            }
        });
    }

    private void onAnimationTick() {
        animPhase += 0.09;
        if (animPhase > Math.PI * 2) {
            animPhase -= Math.PI * 2;
        }

        // Smooth size transitions
        boolean sizeChanged = false;
        if (Math.abs(currentWidth - targetWidth) > 1.0f) {
            currentWidth += (targetWidth - currentWidth) * 0.22f;
            sizeChanged = true;
        } else {
            currentWidth = targetWidth;
        }

        if (Math.abs(currentHeight - targetHeight) > 1.0f) {
            currentHeight += (targetHeight - currentHeight) * 0.22f;
            sizeChanged = true;
        } else {
            currentHeight = targetHeight;
        }

        if (sizeChanged && window != null) {
            int w = Math.round(currentWidth);
            int h = Math.round(currentHeight);
            window.setSize(w, h);
            reposition();
        }

        // Smooth alpha fade transition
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
        if (window != null && window.isVisible()) {
            window.repaint();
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
            int h = Math.round(currentHeight);

            // Centered horizontally, 36px below the top of the working area
            int x = bounds.x + (bounds.width - w) / 2;
            int y = bounds.y + insets.top + 36;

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

    // ── Custom Acrylic Glass Capsule Panel ──────────────────────────────────

    private class CapsulePanel extends JPanel {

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

            RoundRectangle2D pill = new RoundRectangle2D.Float(1, 1, w - 2, h - 2, h, h);

            // 1. Acrylic dark obsidian background
            int bgAlphaTop = (int) (240 * currentAlpha);
            int bgAlphaBottom = (int) (220 * currentAlpha);
            GradientPaint bgGradient = new GradientPaint(
                    0, 0, new Color(15, 23, 42, Math.min(255, Math.max(0, bgAlphaTop))),
                    0, h, new Color(9, 12, 20, Math.min(255, Math.max(0, bgAlphaBottom)))
            );
            g2.setPaint(bgGradient);
            g2.fill(pill);

            // 2. Subtle top glass reflection sheen
            int glassAlpha = (int) (45 * currentAlpha);
            GradientPaint glassGradient = new GradientPaint(
                    0, 1, new Color(255, 255, 255, glassAlpha),
                    0, h * 0.55f, new Color(255, 255, 255, 0)
            );
            g2.setPaint(glassGradient);
            g2.fill(pill);

            // 3. State-aware luminous glass rim stroke
            Color accentColor = getActiveStateColor(currentState);
            int rimAlpha = (int) (currentState == CapsuleState.STANDBY ? 60 * currentAlpha : 110 * currentAlpha);
            Color rimColor = new Color(
                    (148 + accentColor.getRed()) / 2,
                    (163 + accentColor.getGreen()) / 2,
                    (184 + accentColor.getBlue()) / 2,
                    Math.min(255, Math.max(0, rimAlpha))
            );
            g2.setColor(rimColor);
            g2.setStroke(new BasicStroke(1.2f));
            g2.draw(pill);

            // 4. Status Light (Orb / Equalizer Waveform)
            drawStatusOrb(g2, h);

            // 5. Typography
            drawTypography(g2, h);

            g2.dispose();
        }

        private void drawSpeakingWaveform(Graphics2D g2, Color baseColor, int h) {
            float startX = 14.0f;
            float barWidth = 2.4f;
            float barGap = 3.0f;
            float centerY = h / 2.0f;
            int baseAlpha = (int) (245 * currentAlpha);

            g2.setColor(new Color(baseColor.getRed(), baseColor.getGreen(), baseColor.getBlue(), Math.min(255, baseAlpha)));
            for (int i = 0; i < 4; i++) {
                double phaseOffset = i * 0.9;
                double wave = Math.abs(Math.sin(animPhase * 2.2 + phaseOffset));
                float barHeight = (float) (6.0 + wave * 14.0);
                float x = startX + i * (barWidth + barGap);
                float y = centerY - barHeight / 2.0f;
                RoundRectangle2D bar = new RoundRectangle2D.Float(x, y, barWidth, barHeight, barWidth, barWidth);
                g2.fill(bar);
            }
        }

        private void drawStatusOrb(Graphics2D g2, int h) {
            Color baseColor = getActiveStateColor(currentState);

            if (currentState == CapsuleState.SPEAKING) {
                drawSpeakingWaveform(g2, baseColor, h);
                return;
            }

            double pulse = Math.sin(animPhase);
            float orbCenterX = currentState == CapsuleState.STANDBY ? 18.0f : 20.0f;
            float orbCenterY = h / 2.0f;

            float haloRadius;
            int haloBaseAlpha;

            switch (currentState) {
                case LISTENING -> {
                    haloRadius = (float) (8.5 + pulse * 3.0);
                    haloBaseAlpha = (int) ((65 + pulse * 25) * currentAlpha);
                }
                case THINKING -> {
                    double fastPulse = Math.sin(animPhase * 2.5);
                    haloRadius = (float) (8.0 + fastPulse * 2.5);
                    haloBaseAlpha = (int) ((70 + fastPulse * 30) * currentAlpha);
                }
                case SLEEPING -> {
                    haloRadius = 7.0f;
                    haloBaseAlpha = (int) (45 * currentAlpha);
                }
                default -> { // STANDBY / IDLE
                    haloRadius = (float) (5.5 + pulse * 1.5);
                    haloBaseAlpha = (int) ((40 + pulse * 15) * currentAlpha);
                }
            }

            // Draw outer diffuse halo
            int safeHaloAlpha = Math.min(255, Math.max(0, haloBaseAlpha));
            g2.setColor(new Color(baseColor.getRed(), baseColor.getGreen(), baseColor.getBlue(), safeHaloAlpha));
            g2.fill(new Ellipse2D.Float(
                    orbCenterX - haloRadius,
                    orbCenterY - haloRadius,
                    haloRadius * 2,
                    haloRadius * 2
            ));

            // Draw core glowing orb
            float coreRadius = currentState == CapsuleState.STANDBY ? 3.6f : 4.8f;
            int coreAlpha = (int) (245 * currentAlpha);
            g2.setColor(new Color(baseColor.getRed(), baseColor.getGreen(), baseColor.getBlue(), Math.min(255, coreAlpha)));
            g2.fill(new Ellipse2D.Float(
                    orbCenterX - coreRadius,
                    orbCenterY - coreRadius,
                    coreRadius * 2,
                    coreRadius * 2
            ));

            // Specular highlight
            g2.setColor(new Color(255, 255, 255, (int) (190 * currentAlpha)));
            g2.fill(new Ellipse2D.Float(
                    orbCenterX - 1.5f,
                    orbCenterY - 2.2f,
                    2.0f,
                    1.5f
            ));
        }

        private void drawTypography(Graphics2D g2, int h) {
            float textStartX = currentState == CapsuleState.STANDBY ? 32.0f : 38.0f;
            int textY = currentState == CapsuleState.STANDBY ? 18 : 27;

            // "NETRA" brand name
            Font brandFont = new Font("Segoe UI", Font.BOLD, currentState == CapsuleState.STANDBY ? 11 : 12);
            g2.setFont(brandFont);
            int brandAlpha = (int) (245 * currentAlpha);
            g2.setColor(new Color(255, 255, 255, Math.min(255, brandAlpha)));
            g2.drawString("NETRA", textStartX, textY);

            if (currentState == CapsuleState.STANDBY) {
                return; // Compact pill only needs brand name and breathing dot
            }

            FontMetrics fm = g2.getFontMetrics();
            int brandWidth = fm.stringWidth("NETRA");

            // Separator bullet
            int sepAlpha = (int) (120 * currentAlpha);
            g2.setColor(new Color(148, 163, 184, Math.min(255, sepAlpha)));
            g2.drawString(" • ", textStartX + brandWidth, textY);
            int sepWidth = fm.stringWidth(" • ");

            // Status label or custom detail action text (truncated cleanly inside pill width)
            String labelText = customDetail != null && !customDetail.isBlank() ? customDetail : currentState.getLabel();
            Color accentColor = getActiveStateColor(currentState);
            Font labelFont = new Font("Segoe UI", Font.BOLD, 11);
            g2.setFont(labelFont);
            FontMetrics labelFm = g2.getFontMetrics();
            int labelStartX = Math.round(textStartX) + brandWidth + sepWidth;
            int maxLabelWidth = Math.max(20, getWidth() - labelStartX - 14);
            if (labelFm.stringWidth(labelText) > maxLabelWidth) {
                while (labelText.length() > 1 && labelFm.stringWidth(labelText + "...") > maxLabelWidth) {
                    labelText = labelText.substring(0, labelText.length() - 1);
                }
                labelText = labelText + "...";
            }
            int labelAlpha = (int) (235 * currentAlpha);
            g2.setColor(new Color(accentColor.getRed(), accentColor.getGreen(), accentColor.getBlue(), Math.min(255, labelAlpha)));
            g2.drawString(labelText, labelStartX, textY);
        }

        private Color getActiveStateColor(CapsuleState state) {
            return switch (state) {
                case LISTENING -> new Color(0, 229, 255);   // Cyan
                case THINKING  -> new Color(255, 179, 0);   // Amber
                case SPEAKING  -> new Color(0, 230, 118);   // Emerald
                case SLEEPING  -> new Color(168, 85, 247);  // Lavender
                default        -> new Color(0, 229, 255);   // Cyan breathing for Standby
            };
        }
    }
}
