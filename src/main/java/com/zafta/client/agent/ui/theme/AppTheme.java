package com.zafta.client.agent.ui.theme;

import java.awt.Color;

/**
 * Unified Bank Tejarat (Light) and Slate Charcoal (Dark) color palette for client-agent.
 * Mirrors qms-front design tokens for visual consistency across the suite.
 */
public final class AppTheme {

    // Brand accents
    public static final Color MIDNIGHT = new Color(0x071435);
    public static final Color DEEP_BLUE = new Color(0x0F2362);
    public static final Color PERSIAN_BLUE = new Color(0x1D3CAA);
    public static final Color CLEAR_BLUE = new Color(0x3478F5);
    public static final Color DIRTY_BLUE = new Color(0x408A9B);
    public static final Color SLATE_ACCENT = new Color(0x3B82F6);
    public static final Color SLATE_CYAN = new Color(0x38BDF8);

    // Semantic colors
    public static final Color SUCCESS = new Color(0x50A75E);
    public static final Color SUCCESS_LIGHT_BG = new Color(0xECFDF5);
    public static final Color SUCCESS_DARK_BG = new Color(0x10, 0x35, 0x26);
    public static final Color SUCCESS_TEXT_DARK = new Color(0x6EE7B7);

    public static final Color WARNING = new Color(0xEE9938);
    public static final Color WARNING_LIGHT_BG = new Color(0xFFFBEB);
    public static final Color WARNING_DARK_BG = new Color(0x3B, 0x26, 0x0A);
    public static final Color WARNING_TEXT_DARK = new Color(0xFCD34D);

    public static final Color DANGER = new Color(0xCA4930);
    public static final Color DANGER_LIGHT_BG = new Color(0xFEF2F2);
    public static final Color DANGER_DARK_BG = new Color(0x3D, 0x16, 0x18);
    public static final Color DANGER_TEXT_DARK = new Color(0xFCA5A5);

    private static volatile boolean darkMode = false;

    private AppTheme() {}

    public static boolean isDark() {
        return darkMode;
    }

    public static void setDark(boolean dark) {
        darkMode = dark;
    }

    public static Color bg() {
        return darkMode ? new Color(0x0B1120) : new Color(0xF3F6FC);
    }

    public static Color surface() {
        return darkMode ? new Color(0x111827) : Color.WHITE;
    }

    public static Color elevated() {
        return darkMode ? new Color(0x1E293B) : new Color(0xF8FAFF);
    }

    public static Color border() {
        return darkMode ? new Color(0x334155) : new Color(0xDBE6F6);
    }

    public static Color borderSubtle() {
        return darkMode ? new Color(0x1E293B) : new Color(0xEAF0FA);
    }

    public static Color text() {
        return darkMode ? new Color(0xF1F5F9) : MIDNIGHT;
    }

    public static Color textMuted() {
        return darkMode ? new Color(0x94A3B8) : new Color(0x4F607A);
    }

    public static Color primary() {
        return darkMode ? SLATE_ACCENT : PERSIAN_BLUE;
    }

    public static Color heroStart() {
        return darkMode ? new Color(0x0F172A) : MIDNIGHT;
    }

    public static Color heroMid() {
        return darkMode ? new Color(0x1E293B) : DEEP_BLUE;
    }

    public static Color heroEnd() {
        return darkMode ? new Color(0x1D, 0x3C, 0xAA, 190) : PERSIAN_BLUE;
    }

    public static Color consoleBg() {
        return darkMode ? new Color(0x060A13) : new Color(0x0F172A);
    }

    public static Color consoleFg() {
        return new Color(0xE2E8F0);
    }

    public static Color consoleHeaderBg() {
        return darkMode ? new Color(0x1E293B) : new Color(0xF1F5F9);
    }

    public static Color keycapBg() {
        return darkMode ? new Color(0x1E293B) : new Color(0xEEF2FA);
    }

    public static Color keycapBorder() {
        return darkMode ? new Color(0x475569) : new Color(0xCBD5E1);
    }
}
