package com.zafta.client.agent.ui;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.FlatLightLaf;
import com.zafta.client.agent.ui.theme.AppTheme;

import javax.swing.*;
import java.util.prefs.Preferences;

public final class UIInitializer {

    private static final String PREF_DARK_MODE = "ui.darkMode";

    private UIInitializer() {}

    public static boolean loadPersistedDarkMode() {
        try {
            return Preferences.userNodeForPackage(UIInitializer.class).getBoolean(PREF_DARK_MODE, false);
        } catch (Exception ignored) {
            return false;
        }
    }

    public static void init(boolean dark) {
        AppTheme.setDark(dark);
        applyLookAndFeel(dark);
        applyGlobalTokens();
        applyPersianUIFont();
        applyEnglishUIFont();
    }

    public static void switchTheme(boolean dark) {
        try {
            Preferences.userNodeForPackage(UIInitializer.class).putBoolean(PREF_DARK_MODE, dark);
        } catch (Exception ignored) {
            // Ignore preference persistence errors
        }
        init(dark);
        FlatLaf.updateUI();
    }

    private static void applyGlobalTokens() {
        UIManager.put("Component.arc", 10);
        UIManager.put("Button.arc", 10);
        UIManager.put("TextComponent.arc", 10);
        UIManager.put("CheckBox.arc", 6);
        UIManager.put("ScrollBar.thumbArc", 999);
        UIManager.put("ScrollBar.width", 10);
        UIManager.put("Component.focusWidth", 2);
        UIManager.put("Panel.background", AppTheme.bg());
        UIManager.put("OptionPane.background", AppTheme.surface());
        UIManager.put("OptionPane.messageForeground", AppTheme.text());
        java.awt.Color primary = AppTheme.primary();
        java.awt.Color primaryHover = AppTheme.isDark()
                ? new java.awt.Color(0x60A5FA)
                : new java.awt.Color(0x2851CC);
        java.awt.Color primaryPressed = AppTheme.isDark()
                ? new java.awt.Color(0x2563EB)
                : AppTheme.DEEP_BLUE;

        UIManager.put("Button.default.background", primary);
        UIManager.put("Button.default.foreground", java.awt.Color.WHITE);
        UIManager.put("Button.default.focusedBackground", primaryHover);
        UIManager.put("Button.default.hoverBackground", primaryHover);
        UIManager.put("Button.default.pressedBackground", primaryPressed);
        UIManager.put("Button.default.borderColor", primary);
        UIManager.put("Button.default.focusedBorderColor", AppTheme.isDark() ? AppTheme.SLATE_CYAN : AppTheme.CLEAR_BLUE);
        UIManager.put("Button.default.hoverBorderColor", primaryHover);
        UIManager.put("Component.focusedBorderColor", primary);
        UIManager.put("Separator.foreground", AppTheme.border());
    }

    private static void applyPersianUIFont() {
        String[] persianKeys = {
                "Label.font",
                "Button.font",
                "ToggleButton.font",
                "RadioButton.font",
                "CheckBox.font",
                "Menu.font",
                "MenuItem.font",
                "PopupMenu.font",
                "ToolTip.font",
                "TitledBorder.font",
                "TabbedPane.font",
                "OptionPane.font",
                "ComboBox.font",
                "TextField.font",
                "PasswordField.font"
        };
        for (String key : persianKeys) {
            UIManager.put(key, AppFonts.PERSIAN);
        }
    }

    private static void applyEnglishUIFont() {
        UIManager.put("TextArea.font", AppFonts.MONO);
        UIManager.put("TextPane.font", AppFonts.MONO);
        UIManager.put("EditorPane.font", AppFonts.MONO);
        UIManager.put("Table.font", AppFonts.ENGLISH);
        UIManager.put("List.font", AppFonts.ENGLISH);
    }

    private static void applyLookAndFeel(boolean dark) {
        try {
            if (dark) {
                FlatDarkLaf.setup();
            } else {
                FlatLightLaf.setup();
            }
        } catch (Exception ignored) {
            // Fallback gracefully
        }
    }
}
