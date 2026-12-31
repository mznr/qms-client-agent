package com.zafta.client.agent.ui.dialogs;

import com.zafta.client.agent.ui.AppFonts;

import javax.swing.*;
import javax.swing.plaf.FontUIResource;
import java.awt.*;
import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;

public final class DialogUtils {

    public static final String ACK_BUTTON_TEXT = "متوجه شدم";

    private DialogUtils() {}

    public static String wrapRtlHtml(String message, int widthPx) {
        String safe = message == null ? "" : message
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\n", "<br/>");
        return "<html><body dir='rtl' style='direction:rtl;text-align:right;width:"
                + widthPx
                + "px;line-height:1.55;margin:0;padding:2px 2px 10px 2px;'>"
                + safe
                + "</body></html>";
    }

    private static JLabel createPopupLabel(String message) {
        JLabel label = new JLabel(wrapRtlHtml(message, 370), SwingConstants.RIGHT);
        label.setComponentOrientation(ComponentOrientation.RIGHT_TO_LEFT);
        label.setFont(AppFonts.PERSIAN.deriveFont(13.5f));
        label.setBorder(BorderFactory.createEmptyBorder(4, 6, 10, 6));
        label.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
        return label;
    }

    private static void applyOptionPaneStyle(Component root) {
        if (root == null) {
            return;
        }
        if (root instanceof JButton btn) {
            btn.setFont(AppFonts.PERSIAN_BOLD.deriveFont(13f));
            btn.setMargin(new Insets(6, 16, 6, 16));
        } else if (root instanceof JLabel lbl) {
            lbl.setFont(AppFonts.PERSIAN.deriveFont(13.5f));
            lbl.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
        }
        if (root instanceof Container c) {
            for (Component child : c.getComponents()) {
                applyOptionPaneStyle(child);
            }
        }
    }

    private static int showRtlOptionDialog(
            Component parent,
            String title,
            String msg,
            int messageType,
            String... options) {
        JOptionPane pane = new JOptionPane(
                createPopupLabel(msg),
                messageType,
                JOptionPane.DEFAULT_OPTION,
                null,
                options,
                options[0]
        );
        pane.applyComponentOrientation(ComponentOrientation.RIGHT_TO_LEFT);
        applyOptionPaneStyle(pane);
        JDialog dialog = pane.createDialog(parent, title);
        dialog.applyComponentOrientation(ComponentOrientation.RIGHT_TO_LEFT);
        dialog.pack();
        dialog.setLocationRelativeTo(parent);
        dialog.setAlwaysOnTop(true);
        dialog.setVisible(true);
        dialog.dispose();
        Object selected = pane.getValue();
        for (int i = 0; i < options.length; i++) {
            if (options[i].equals(selected)) {
                return i;
            }
        }
        return JOptionPane.CLOSED_OPTION;
    }

    public static boolean confirm(Component parent, String title, String msg) {
        return showRtlOptionDialog(parent, title, msg, JOptionPane.QUESTION_MESSAGE, "بله", "انصراف") == 0;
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
        return showRtlOptionDialog(parent, title, msg, messageType, options);
    }

    public static void info(Component parent, String msg) {
        showRtlOptionDialog(parent, "توجه", msg, JOptionPane.INFORMATION_MESSAGE, ACK_BUTTON_TEXT);
    }

    public static void error(Component parent, String msg) {
        showRtlOptionDialog(parent, "خطا", msg, JOptionPane.ERROR_MESSAGE, ACK_BUTTON_TEXT);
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