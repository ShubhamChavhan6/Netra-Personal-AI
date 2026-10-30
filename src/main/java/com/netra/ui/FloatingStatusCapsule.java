package com.netra.ui;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import javax.swing.*;
import java.awt.*;
import java.awt.geom.Ellipse2D;
import java.awt.geom.RoundRectangle2D;

/**
 * FloatingStatusCapsule — Native Windows Non-Intrusive Head-Up Display (HUD).
 *
 * Characteristics:
 * - Anchored ~24px above the Windows taskbar in the bottom-right monitor corner.
 * - Zero Window Chrome: No title bar, borders, taskbar icon, or close button.
 * - Non-Stealing Presence: Unfocusable, never interrupts keystrokes in IDE, terminal, or games.
 * - Deep obsidian translucent acrylic canvas with 1px slate-gray stroke.
 * - Glowing multi-state status orb (Listening, Thinking, Speaking, Idle).
 * - Smooth 0.3s fade-out to invisible when idle (0% CPU drain).
 */
@Component
public class FloatingStatusCapsule {

    private static final Logger log = LoggerFactory.getLogger(FloatingStatusCapsule.class);

    public enum CapsuleState {
        IDLE(""),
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

    private static final int CAPSULE_HEIGHT = 38;
    private static final int CAPSULE_WIDTH = 185;
    private static final int MARGIN_OFFSET = 24;

    private JWindow window;
    private CapsulePanel panel;
    private Timer animationTimer;

    private volatile CapsuleState currentState = CapsuleState.IDLE;
    private float currentAlpha = 0.0f;
    private float targetAlpha = 0.0f;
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
            window.setType(Window.Type.UTILITY);
            window.setAlwaysOnTop(true);
            window.setFocusableWindowState(false);
            window.setFocusable(false);
            window.setBackground(new Color(0, 0, 0, 0));

            panel = new CapsulePanel();
            window.setContentPane(panel);
            window.setSize(CAPSULE_WIDTH, CAPSULE_HEIGHT);

            reposition();

            // 40 FPS animation loop (25ms tick)
            animationTimer = new Timer(25, e -> onAnimationTick());
            window.setVisible(false);

            log.info("[StatusCapsule] Native floating status capsule initialized successfully.");
        } catch (Exception e) {
            log.warn("[StatusCapsule] Could not initialize floating HUD window: {}", e.getMessage());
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
        if (window == null) return;

        SwingUtilities.invokeLater(() -> {
            this.currentState = state;
            if (state == CapsuleState.IDLE) {
                targetAlpha = 0.0f;
            } else {
                targetAlpha = 1.0f;
                if (!window.isVisible()) {
                    reposition();
                    window.setVisible(true);
                }
                if (!animationTimer.isRunning()) {
                    animationTimer.start();
                }
            }
        });
    }

    private void onAnimationTick() {
        animPhase += 0.09;
        if (animPhase > Math.PI * 2) {
            animPhase -= Math.PI * 2;
        }

        // Smooth alpha fade transition
        if (Math.abs(currentAlpha - targetAlpha) > 0.01f) {
            if (currentAlpha < targetAlpha) {
                currentAlpha = Math.min(1.0f, currentAlpha + 0.08f);
            } else {
                currentAlpha = Math.max(0.0f, currentAlpha - 0.08f);
            }
        } else {
            currentAlpha = targetAlpha;
            // Stop timer when completely faded out to save CPU
            if (currentAlpha <= 0.0f && targetAlpha <= 0.0f) {
                window.setVisible(false);
                animationTimer.stop();
            }
        }

        panel.repaint();
    }

    private void reposition() {
        try {
            GraphicsEnvironment ge = GraphicsEnvironment.getLocalGraphicsEnvironment();
            GraphicsDevice gd = ge.getDefaultScreenDevice();
            GraphicsConfiguration gc = gd.getDefaultConfiguration();
            Rectangle bounds = gc.getBounds();
            Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(gc);

            int usableRight = bounds.x + bounds.width - insets.right;
            int usableBottom = bounds.y + bounds.height - insets.bottom;

            int x = usableRight - CAPSULE_WIDTH - MARGIN_OFFSET;
            int y = usableBottom - CAPSULE_HEIGHT - MARGIN_OFFSET;

            window.setLocation(x, y);
        } catch (Exception ignored) {}
    }

    // ── Custom Acrylic Glass Capsule Panel ──────────────────────────────────

    private class CapsulePanel extends JPanel {

        public CapsulePanel() {
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (currentAlpha <= 0.005f) return;

            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB);
            g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);

            int w = getWidth();
            int h = getHeight();

            // Capsule geometry: pill with radius = h
            RoundRectangle2D pill = new RoundRectangle2D.Float(1, 1, w - 2, h - 2, h, h);

            // 1. Acrylic dark obsidian background (~88% opacity)
            int bgAlpha = (int) (225 * currentAlpha);
            g2.setColor(new Color(15, 17, 23, Math.min(255, Math.max(0, bgAlpha))));
            g2.fill(pill);

            // 2. Subtle top glass reflection gradient
            int glassAlpha = (int) (35 * currentAlpha);
            GradientPaint glassGradient = new GradientPaint(
                    0, 1, new Color(255, 255, 255, glassAlpha),
                    0, h / 2f, new Color(255, 255, 255, 0)
            );
            g2.setPaint(glassGradient);
            g2.fill(pill);

            // 3. Razor-thin 1px slate-gray stroke around rim
            int strokeAlpha = (int) (65 * currentAlpha);
            g2.setColor(new Color(148, 163, 184, strokeAlpha));
            g2.setStroke(new BasicStroke(1.0f));
            g2.draw(pill);

            // 4. Status Light (Orb + Diffuse Translucent Halo)
            drawStatusOrb(g2);

            // 5. Typography: "NETRA: <State>"
            drawTypography(g2);

            g2.dispose();
        }

        private void drawStatusOrb(Graphics2D g2) {
            double pulse = Math.sin(animPhase);
            float orbCenterX = 20.0f;
            float orbCenterY = CAPSULE_HEIGHT / 2.0f;

            Color baseColor;
            float haloRadius;
            int haloBaseAlpha;

            switch (currentState) {
                case LISTENING -> {
                    // Electric Blue / Cyan — rhythmic breathing pulse
                    baseColor = new Color(0, 229, 255);
                    haloRadius = (float) (8.0 + pulse * 2.8);
                    haloBaseAlpha = (int) ((50 + pulse * 25) * currentAlpha);
                }
                case THINKING -> {
                    // Amber / Warm Gold — fast shimmer
                    baseColor = new Color(255, 179, 0);
                    double fastPulse = Math.sin(animPhase * 2.5);
                    haloRadius = (float) (7.5 + fastPulse * 2.0);
                    haloBaseAlpha = (int) ((60 + fastPulse * 30) * currentAlpha);
                }
                case SPEAKING -> {
                    // Emerald Green — steady bright glow
                    baseColor = new Color(0, 230, 118);
                    haloRadius = 9.5f;
                    haloBaseAlpha = (int) (75 * currentAlpha);
                }
                case SLEEPING -> {
                    // Soft Purple / Lavender
                    baseColor = new Color(168, 85, 247);
                    haloRadius = 7.0f;
                    haloBaseAlpha = (int) (40 * currentAlpha);
                }
                default -> {
                    baseColor = new Color(148, 163, 184);
                    haloRadius = 6.0f;
                    haloBaseAlpha = (int) (30 * currentAlpha);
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

            // Draw core 10px solid glowing orb
            float coreRadius = 4.8f;
            int coreAlpha = (int) (245 * currentAlpha);
            g2.setColor(new Color(baseColor.getRed(), baseColor.getGreen(), baseColor.getBlue(), Math.min(255, coreAlpha)));
            g2.fill(new Ellipse2D.Float(
                    orbCenterX - coreRadius,
                    orbCenterY - coreRadius,
                    coreRadius * 2,
                    coreRadius * 2
            ));

            // Core specular micro-highlight
            g2.setColor(new Color(255, 255, 255, (int) (180 * currentAlpha)));
            g2.fill(new Ellipse2D.Float(
                    orbCenterX - 1.8f,
                    orbCenterY - 2.8f,
                    2.2f,
                    1.6f
            ));
        }

        private void drawTypography(Graphics2D g2) {
            float textStartX = 35.0f;
            int textY = 23; // Vertically centered baseline for 38px height

            // "NETRA:" in Semi-Bold White
            Font brandFont = new Font("Segoe UI", Font.BOLD, 12);
            g2.setFont(brandFont);
            int brandAlpha = (int) (245 * currentAlpha);
            g2.setColor(new Color(255, 255, 255, Math.min(255, brandAlpha)));
            g2.drawString("NETRA:", textStartX, textY);

            FontMetrics fm = g2.getFontMetrics();
            int brandWidth = fm.stringWidth("NETRA: ");

            // Status label in lighter neutral tone
            Font labelFont = new Font("Segoe UI", Font.PLAIN, 12);
            g2.setFont(labelFont);
            int labelAlpha = (int) (200 * currentAlpha);
            g2.setColor(new Color(203, 213, 225, Math.min(255, labelAlpha)));
            g2.drawString(currentState.getLabel(), textStartX + brandWidth, textY);
        }
    }
}
