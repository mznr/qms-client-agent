package com.zafta.client.agent.ui.theme;

import javax.swing.Icon;
import java.awt.*;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;

/**
 * Lightweight HiDPI Java2D mono-line vector icons (zero external dependencies).
 */
public final class VectorIcons {

    private VectorIcons() {}

    @FunctionalInterface
    private interface Painter {
        void paint(Graphics2D g, int size, Color color);
    }

    private static Icon make(int size, Color color, Painter painter) {
        return new Icon() {
            @Override
            public void paintIcon(Component c, Graphics g, int x, int y) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                g2.translate(x, y);
                float strokeW = Math.max(1.4f, size / 11f);
                g2.setStroke(new BasicStroke(strokeW, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g2.setColor(color);
                painter.paint(g2, size, color);
                g2.dispose();
            }

            @Override
            public int getIconWidth() {
                return size;
            }

            @Override
            public int getIconHeight() {
                return size;
            }
        };
    }

    public static Icon settings(int size, Color color) {
        return make(size, color, (g, s, c) -> {
            double cx = s / 2.0;
            double cy = s / 2.0;
            double rOuter = s * 0.38;
            double rInner = s * 0.16;
            g.draw(new Ellipse2D.Double(cx - rOuter, cy - rOuter, rOuter * 2, rOuter * 2));
            g.draw(new Ellipse2D.Double(cx - rInner, cy - rInner, rInner * 2, rInner * 2));
            for (int i = 0; i < 6; i++) {
                double ang = Math.toRadians(i * 60);
                double x1 = cx + Math.cos(ang) * (s * 0.38);
                double y1 = cy + Math.sin(ang) * (s * 0.38);
                double x2 = cx + Math.cos(ang) * (s * 0.47);
                double y2 = cy + Math.sin(ang) * (s * 0.47);
                g.draw(new Line2D.Double(x1, y1, x2, y2));
            }
        });
    }

    public static Icon lock(int size, Color color) {
        return make(size, color, (g, s, c) -> {
            double w = s * 0.62;
            double h = s * 0.44;
            double x = (s - w) / 2.0;
            double y = s * 0.44;
            g.draw(new RoundRectangle2D.Double(x, y, w, h, s * 0.14, s * 0.14));
            g.draw(new Arc2D.Double(s * 0.29, s * 0.12, s * 0.42, s * 0.56, 0, 180, Arc2D.OPEN));
            g.fill(new Ellipse2D.Double(s * 0.45, s * 0.60, s * 0.10, s * 0.10));
        });
    }

    public static Icon help(int size, Color color) {
        return make(size, color, (g, s, c) -> {
            g.draw(new Ellipse2D.Double(s * 0.10, s * 0.10, s * 0.80, s * 0.80));
            g.draw(new Arc2D.Double(s * 0.34, s * 0.25, s * 0.32, s * 0.26, -30, 210, Arc2D.OPEN));
            g.draw(new Line2D.Double(s * 0.50, s * 0.51, s * 0.50, s * 0.60));
            g.fill(new Ellipse2D.Double(s * 0.46, s * 0.69, s * 0.08, s * 0.08));
        });
    }

    public static Icon exit(int size, Color color) {
        return make(size, color, (g, s, c) -> {
            Path2D p = new Path2D.Double();
            p.moveTo(s * 0.46, s * 0.16);
            p.lineTo(s * 0.18, s * 0.16);
            p.lineTo(s * 0.18, s * 0.84);
            p.lineTo(s * 0.46, s * 0.84);
            g.draw(p);
            g.draw(new Line2D.Double(s * 0.40, s * 0.50, s * 0.84, s * 0.50));
            Path2D arrow = new Path2D.Double();
            arrow.moveTo(s * 0.68, s * 0.32);
            arrow.lineTo(s * 0.86, s * 0.50);
            arrow.lineTo(s * 0.68, s * 0.68);
            g.draw(arrow);
        });
    }

    public static Icon trash(int size, Color color) {
        return make(size, color, (g, s, c) -> {
            g.draw(new Line2D.Double(s * 0.16, s * 0.26, s * 0.84, s * 0.26));
            g.draw(new RoundRectangle2D.Double(s * 0.36, s * 0.12, s * 0.28, s * 0.14, 3, 3));
            Path2D bin = new Path2D.Double();
            bin.moveTo(s * 0.26, s * 0.26);
            bin.lineTo(s * 0.31, s * 0.86);
            bin.lineTo(s * 0.69, s * 0.86);
            bin.lineTo(s * 0.74, s * 0.26);
            g.draw(bin);
            g.draw(new Line2D.Double(s * 0.44, s * 0.42, s * 0.44, s * 0.72));
            g.draw(new Line2D.Double(s * 0.56, s * 0.42, s * 0.56, s * 0.72));
        });
    }

    public static Icon shield(int size, Color color) {
        return make(size, color, (g, s, c) -> {
            Path2D p = new Path2D.Double();
            p.moveTo(s * 0.50, s * 0.10);
            p.lineTo(s * 0.84, s * 0.24);
            p.lineTo(s * 0.80, s * 0.58);
            p.quadTo(s * 0.72, s * 0.80, s * 0.50, s * 0.90);
            p.quadTo(s * 0.28, s * 0.80, s * 0.20, s * 0.58);
            p.lineTo(s * 0.16, s * 0.24);
            p.closePath();
            g.draw(p);
            Path2D check = new Path2D.Double();
            check.moveTo(s * 0.35, s * 0.50);
            check.lineTo(s * 0.46, s * 0.62);
            check.lineTo(s * 0.66, s * 0.39);
            g.draw(check);
        });
    }

    public static Icon key(int size, Color color) {
        return make(size, color, (g, s, c) -> {
            g.draw(new Ellipse2D.Double(s * 0.12, s * 0.32, s * 0.36, s * 0.36));
            g.draw(new Line2D.Double(s * 0.48, s * 0.50, s * 0.88, s * 0.50));
            g.draw(new Line2D.Double(s * 0.74, s * 0.50, s * 0.74, s * 0.66));
            g.draw(new Line2D.Double(s * 0.86, s * 0.50, s * 0.86, s * 0.64));
        });
    }

    public static Icon terminal(int size, Color color) {
        return make(size, color, (g, s, c) -> {
            g.draw(new RoundRectangle2D.Double(s * 0.10, s * 0.16, s * 0.80, s * 0.68, s * 0.16, s * 0.16));
            Path2D p = new Path2D.Double();
            p.moveTo(s * 0.26, s * 0.38);
            p.lineTo(s * 0.42, s * 0.50);
            p.lineTo(s * 0.26, s * 0.62);
            g.draw(p);
            g.draw(new Line2D.Double(s * 0.50, s * 0.62, s * 0.72, s * 0.62));
        });
    }

    public static Icon sun(int size, Color color) {
        return make(size, color, (g, s, c) -> {
            double cx = s / 2.0;
            double cy = s / 2.0;
            double r = s * 0.20;
            g.draw(new Ellipse2D.Double(cx - r, cy - r, r * 2, r * 2));
            for (int i = 0; i < 8; i++) {
                double ang = Math.toRadians(i * 45);
                g.draw(new Line2D.Double(
                        cx + Math.cos(ang) * (s * 0.32),
                        cy + Math.sin(ang) * (s * 0.32),
                        cx + Math.cos(ang) * (s * 0.44),
                        cy + Math.sin(ang) * (s * 0.44)
                ));
            }
        });
    }

    public static Icon moon(int size, Color color) {
        return make(size, color, (g, s, c) -> {
            Path2D p = new Path2D.Double();
            p.append(new Arc2D.Double(s * 0.18, s * 0.14, s * 0.70, s * 0.72, 100, 220, Arc2D.OPEN), false);
            g.draw(p);
            g.draw(new Arc2D.Double(s * 0.34, s * 0.12, s * 0.54, s * 0.58, 125, 190, Arc2D.OPEN));
        });
    }

    public static Icon statusDot(int size, Color color) {
        return make(size, color, (g, s, c) -> {
            g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), 55));
            g.fill(new Ellipse2D.Double(0, 0, s, s));
            g.setColor(c);
            double pad = s * 0.22;
            g.fill(new Ellipse2D.Double(pad, pad, s - pad * 2, s - pad * 2));
        });
    }

    public static Icon ticket(int size, Color color) {
        return make(size, color, (g, s, c) -> {
            g.draw(new RoundRectangle2D.Double(s * 0.10, s * 0.22, s * 0.80, s * 0.56, s * 0.14, s * 0.14));
            g.draw(new Line2D.Double(s * 0.34, s * 0.22, s * 0.34, s * 0.78));
            g.draw(new Line2D.Double(s * 0.46, s * 0.42, s * 0.78, s * 0.42));
            g.draw(new Line2D.Double(s * 0.46, s * 0.58, s * 0.70, s * 0.58));
        });
    }
}
