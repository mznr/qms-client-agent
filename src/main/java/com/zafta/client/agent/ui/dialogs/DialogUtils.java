package com.zafta.client.agent.ui.dialogs;

import javax.swing.*;
import javax.swing.plaf.FontUIResource;
import java.awt.*;
import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;

public final class DialogUtils {

    private DialogUtils() {}


    public static boolean confirm(Component parent, String title, String msg) {
        String[] options = {"بله", "انصراف"};
        int result = JOptionPane.showOptionDialog(
                parent, msg, title,
                JOptionPane.YES_NO_OPTION,
                JOptionPane.QUESTION_MESSAGE,
                null, options, options[0]
        );
        return result == 0;
    }

    public static int showConfirmOptions(
            Component parent,
            String title,
            String msg,
            int messageType,
            String... options) {
        if (options == null || options.length == 0) {
            return confirm(parent, title, msg) ? 0 : 1;
        }
        return JOptionPane.showOptionDialog(
                parent,
                msg,
                title,
                JOptionPane.DEFAULT_OPTION,
                messageType,
                null,
                options,
                options[0]
        );
    }

    public static void info(Component parent, String msg) {
        String[] options = {"متوجه شدم"};
        JOptionPane.showOptionDialog(
                parent, msg, "توجه",
                JOptionPane.DEFAULT_OPTION,
                JOptionPane.INFORMATION_MESSAGE,
                null, options, options[0]
        );
    }

    public static void error(Component parent, String msg) {
        String[] options = {"متوجه شدم"};
        JOptionPane.showOptionDialog(
                parent, msg, "خطا",
                JOptionPane.DEFAULT_OPTION,
                JOptionPane.ERROR_MESSAGE,
                null, options, options[0]
        );
    }

    private static final String[] FILE_CHOOSER_FONT_KEYS = {
            "Label.font", "Button.font", "ToggleButton.font", "ComboBox.font",
            "List.font", "Table.font", "TableHeader.font", "TextField.font",
            "FileChooser.font", "ToolTip.font", "Panel.font", "ScrollPane.font",
            "MenuItem.font", "PopupMenu.font"
    };

    public static File showEnglishSaveFileDialog(Component parent, String title, File defaultFile) {
        Map<String, Object> previousDefaults = new LinkedHashMap<>();
        FontUIResource englishFont = new FontUIResource(new Font("SansSerif", Font.PLAIN, 12));
        for (String key : FILE_CHOOSER_FONT_KEYS) {
            previousDefaults.put(key, UIManager.get(key));
            UIManager.put(key, englishFont);
        }
        try {
            JFileChooser chooser = new JFileChooser();
            chooser.setDialogTitle(title);
            if (defaultFile != null) {
                chooser.setSelectedFile(defaultFile);
            }
            applyFontRecursively(chooser, englishFont);
            if (chooser.showSaveDialog(parent) == JFileChooser.APPROVE_OPTION) {
                return chooser.getSelectedFile();
            }
            return null;
        } finally {
            for (Map.Entry<String, Object> entry : previousDefaults.entrySet()) {
                UIManager.put(entry.getKey(), entry.getValue());
            }
        }
    }

    public static void applyFontRecursively(Component root, Font font) {
        if (root == null) {
            return;
        }
        root.setFont(font);
        if (root instanceof Container container) {
            for (Component child : container.getComponents()) {
                applyFontRecursively(child, font);
            }
        }
    }


    /*public static boolean confirm(Component parent, String title, String msg) {
        return JOptionPane.showConfirmDialog(parent, msg, title,
                JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION;
    }

    public static void info(Component parent, String msg) {
        JOptionPane.showMessageDialog(parent, msg, "توجه",
                JOptionPane.INFORMATION_MESSAGE);
    }

    public static void error(Component parent, String msg) {
        JOptionPane.showMessageDialog(parent, msg, "خطا",
                JOptionPane.ERROR_MESSAGE);
    }*/
}