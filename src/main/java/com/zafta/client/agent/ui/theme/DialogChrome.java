package com.zafta.client.agent.ui.theme;

import com.zafta.client.agent.ui.AppFonts;

import javax.swing.*;
import java.awt.*;

/**
 * Shared visual chrome helpers for client-agent dialogs (header banner, badges, keycaps).
 */
public final class DialogChrome {

    private DialogChrome() {}

    public static JPanel createGradientBanner(String title, String subtitle, Icon icon) {
        JPanel banner = new JPanel(new BorderLayout(12, 0)) {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                GradientPaint gp = new GradientPaint(
                        0, 0, AppTheme.heroStart(),
                        getWidth(), getHeight(), AppTheme.heroEnd()
                );
                g2.setPaint(gp);
                g2.fillRect(0, 0, getWidth(), getHeight());
                g2.dispose();
            }
        };
        banner.setOpaque(false);
        banner.setBorder(BorderFactory.createEmptyBorder(14, 18, 14, 18));

        JPanel textCol = new JPanel();
        textCol.setOpaque(false);
        textCol.setLayout(new BoxLayout(textCol, BoxLayout.Y_AXIS));

        JLabel titleLabel = new JLabel(title, SwingConstants.RIGHT);
        titleLabel.setFont(AppFonts.PERSIAN_BOLD.deriveFont(15.5f));
        titleLabel.setForeground(Color.WHITE);
        titleLabel.setAlignmentX(Component.RIGHT_ALIGNMENT);
        textCol.add(titleLabel);

        if (subtitle != null && !subtitle.isBlank()) {
            textCol.add(Box.createVerticalStrut(3));
            JLabel subLabel = new JLabel(subtitle, SwingConstants.RIGHT);
            subLabel.setFont(AppFonts.PERSIAN.deriveFont(11.5f));
            subLabel.setForeground(new Color(255, 255, 255, 210));
            subLabel.setAlignmentX(Component.RIGHT_ALIGNMENT);
            textCol.add(subLabel);
        }

        banner.add(textCol, BorderLayout.CENTER);
        if (icon != null) {
            JLabel iconBox = new JLabel(icon) {
                @Override
                protected void paintComponent(Graphics g) {
                    Graphics2D g2 = (Graphics2D) g.create();
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g2.setColor(new Color(255, 255, 255, 36));
                    g2.fillRoundRect(0, 0, getWidth(), getHeight(), 10, 10);
                    g2.dispose();
                    super.paintComponent(g);
                }
            };
            iconBox.setPreferredSize(new Dimension(38, 38));
            iconBox.setHorizontalAlignment(SwingConstants.CENTER);
            banner.add(iconBox, BorderLayout.EAST);
        }
        return banner;
    }

    public static JLabel createKeycap(String text) {
        JLabel cap = new JLabel(text, SwingConstants.CENTER) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(AppTheme.keycapBg());
                g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 8, 8);
                g2.setColor(AppTheme.keycapBorder());
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 8, 8);
                g2.dispose();
                super.paintComponent(g);
            }
        };
        cap.setOpaque(false);
        cap.setForeground(AppTheme.text());
        cap.setFont(AppFonts.MONO.deriveFont(Font.BOLD, 11.5f));
        cap.setBorder(BorderFactory.createEmptyBorder(4, 10, 4, 10));
        return cap;
    }

    public static JPanel createPill(JLabel label, Color bg, Color fg, Color borderColor) {
        JPanel pill = new JPanel(new BorderLayout()) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(bg);
                g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 999, 999);
                g2.setColor(borderColor);
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 999, 999);
                g2.dispose();
                super.paintComponent(g);
            }
        };
        pill.setOpaque(false);
        pill.setBorder(BorderFactory.createEmptyBorder(5, 12, 5, 12));
        label.setForeground(fg);
        pill.add(label, BorderLayout.CENTER);
        return pill;
    }
}
