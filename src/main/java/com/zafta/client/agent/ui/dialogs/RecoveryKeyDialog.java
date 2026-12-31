package com.zafta.client.agent.ui.dialogs;

import com.zafta.client.agent.ui.AppFonts;
import com.zafta.client.agent.ui.theme.AppTheme;
import com.zafta.client.agent.ui.theme.DialogChrome;
import com.zafta.client.agent.ui.theme.VectorIcons;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

/**
 * Displays the one-time Master Recovery Key generated on password setup, change, or reset,
 * allowing clipboard copy or plain-text backup before closing.
 */
public class RecoveryKeyDialog extends JDialog {

    private final char[] recoveryKey;
    private final String introMessage;
    private final JTextField keyField = new JTextField(28);
    private final JCheckBox ackCheckBox = new JCheckBox("کد بازیابی را در محل امن یادداشت یا ذخیره کردم");
    private final JLabel feedbackLabel = new JLabel(" ", SwingConstants.RIGHT);
    private final JButton doneButton = new JButton("تأیید و ادامه");

    public RecoveryKeyDialog(Window parent, char[] recoveryKey, String introMessage) {
        super(parent, "کد بازیابی اصلی تنظیمات", ModalityType.APPLICATION_MODAL);
        this.recoveryKey = recoveryKey != null ? recoveryKey.clone() : new char[0];
        this.introMessage = introMessage;
        initUI();
    }

    private void initUI() {
        setResizable(false);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                attemptClose();
            }
        });

        JPanel content = new JPanel(new GridBagLayout());
        content.setOpaque(false);
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(6, 6, 6, 6);
        c.fill = GridBagConstraints.HORIZONTAL;
        c.gridx = 0;
        c.gridwidth = 2;
        int row = 0;

        String headerText = (introMessage != null && !introMessage.isBlank())
                ? introMessage
                : "این کد بازیابی فقط یک‌بار نمایش داده می‌شود. در صورت فراموشی رمز عبور تنظیمات، تنها با این کد (یا اسکریپت مدیر سیستم) امکان بازنشانی وجود دارد.";
        JLabel infoLabel = new JLabel(
                "<html><div style='text-align:right;width:400px;line-height:1.6;'>" + headerText + "</div></html>",
                SwingConstants.RIGHT
        );
        infoLabel.setFont(AppFonts.PERSIAN.deriveFont(12f));
        infoLabel.setForeground(AppTheme.isDark() ? AppTheme.SLATE_CYAN : AppTheme.DEEP_BLUE);
        c.gridy = row++;
        content.add(infoLabel, c);

        keyField.setText(new String(recoveryKey));
        keyField.setEditable(false);
        keyField.setHorizontalAlignment(JTextField.CENTER);
        keyField.setFont(AppFonts.MONO.deriveFont(Font.BOLD, 14f));
        keyField.setBackground(AppTheme.elevated());
        keyField.setForeground(AppTheme.text());
        keyField.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(AppTheme.border()),
                BorderFactory.createEmptyBorder(8, 12, 8, 12)
        ));
        c.gridy = row++;
        content.add(keyField, c);

        JButton copyBtn = new JButton("کپی کد بازیابی");
        copyBtn.setFont(AppFonts.PERSIAN.deriveFont(12f));
        JButton saveBtn = new JButton("ذخیره در فایل متنی");
        saveBtn.setFont(AppFonts.PERSIAN.deriveFont(12f));
        copyBtn.addActionListener(e -> copyToClipboard());
        saveBtn.addActionListener(e -> saveToFile());

        JPanel actionRow = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 0));
        actionRow.setOpaque(false);
        actionRow.add(copyBtn);
        actionRow.add(saveBtn);
        c.gridy = row++;
        content.add(actionRow, c);

        feedbackLabel.setForeground(AppTheme.isDark() ? AppTheme.SUCCESS_TEXT_DARK : new Color(0x166534));
        feedbackLabel.setFont(AppFonts.PERSIAN.deriveFont(12f));
        c.gridy = row++;
        content.add(feedbackLabel, c);

        ackCheckBox.setOpaque(false);
        ackCheckBox.setFont(AppFonts.PERSIAN.deriveFont(12f));
        ackCheckBox.setForeground(AppTheme.text());
        ackCheckBox.setComponentOrientation(ComponentOrientation.RIGHT_TO_LEFT);
        ackCheckBox.setHorizontalAlignment(SwingConstants.RIGHT);
        ackCheckBox.addActionListener(e -> doneButton.setEnabled(ackCheckBox.isSelected()));
        c.gridy = row++;
        content.add(ackCheckBox, c);

        doneButton.setFont(AppFonts.PERSIAN_BOLD.deriveFont(12f));
        doneButton.setBackground(AppTheme.primary());
        doneButton.setForeground(Color.WHITE);
        doneButton.setFocusPainted(false);
        doneButton.setEnabled(false);
        doneButton.addActionListener(e -> attemptClose());
        JPanel bottomButtons = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 0));
        bottomButtons.setOpaque(false);
        bottomButtons.setBorder(BorderFactory.createEmptyBorder(8, 16, 14, 16));
        bottomButtons.add(doneButton);

        JPanel body = new JPanel(new BorderLayout());
        body.setBackground(AppTheme.bg());
        body.setBorder(BorderFactory.createEmptyBorder(14, 18, 4, 18));
        JPanel card = new JPanel(new BorderLayout());
        card.setBackground(AppTheme.surface());
        card.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(AppTheme.border()),
                BorderFactory.createEmptyBorder(12, 14, 12, 14)
        ));
        card.add(content, BorderLayout.CENTER);
        body.add(card, BorderLayout.CENTER);

        JPanel main = new JPanel(new BorderLayout());
        main.setBackground(AppTheme.bg());
        main.add(DialogChrome.createGradientBanner(
                "کد بازیابی اصلی تنظیمات",
                "تنها یک بار نمایش داده می‌شود — در محل امن ذخیره کنید",
                VectorIcons.key(20, Color.WHITE)
        ), BorderLayout.NORTH);
        main.add(body, BorderLayout.CENTER);
        main.add(bottomButtons, BorderLayout.SOUTH);

        setContentPane(main);
        getRootPane().setDefaultButton(doneButton);
        pack();
        setLocationRelativeTo(getParent());
        setAlwaysOnTop(true);
    }

    private void copyToClipboard() {
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(new String(recoveryKey)), null);
        feedbackLabel.setForeground(AppTheme.isDark() ? AppTheme.SUCCESS_TEXT_DARK : new Color(0x166534));
        feedbackLabel.setText("کد بازیابی در حافظه موقت کپی شد.");
    }

    private void saveToFile() {
        File target = DialogUtils.showEnglishSaveFileDialog(
                this,
                "Save Master Recovery Key",
                new File("zafta-client-agent-recovery-key.txt")
        );
        if (target == null) {
            return;
        }
        try {
            String content = "Zafta Client-Agent - Settings Master Recovery Key\n"
                    + "Keep this file offline in a secure location and remove copies from shared computers.\n\n"
                    + "Recovery Key: " + new String(recoveryKey) + "\n";
            Files.writeString(target.toPath(), content, StandardCharsets.UTF_8);
            feedbackLabel.setForeground(AppTheme.isDark() ? AppTheme.SUCCESS_TEXT_DARK : new Color(0x166534));
            feedbackLabel.setText("کد بازیابی با موفقیت در فایل ذخیره شد.");
            ackCheckBox.setSelected(true);
            doneButton.setEnabled(true);
        } catch (Exception ex) {
            DialogUtils.error(this, "خطا در ذخیره فایل کد بازیابی: " + ex.getMessage());
        }
    }

    private void attemptClose() {
        if (!ackCheckBox.isSelected()) {
            DialogUtils.error(this, "لطفاً پیش از بستن، کد بازیابی را کپی یا ذخیره کرده و گزینه تأیید را علامت بزنید.");
            return;
        }
        dispose();
    }

    @Override
    public void dispose() {
        Arrays.fill(recoveryKey, '\0');
        keyField.setText("");
        super.dispose();
    }
}
