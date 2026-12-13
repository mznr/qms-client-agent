package com.zafta.client.agent.ui.dialogs;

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
                "<html><div style='text-align:right;width:390px;line-height:1.5;'>" + headerText + "</div></html>",
                SwingConstants.RIGHT
        );
        infoLabel.setForeground(new Color(0, 90, 156));
        c.gridy = row++;
        content.add(infoLabel, c);

        keyField.setText(new String(recoveryKey));
        keyField.setEditable(false);
        keyField.setHorizontalAlignment(JTextField.CENTER);
        keyField.setFont(new Font(Font.MONOSPACED, Font.BOLD, 14));
        keyField.setBackground(new Color(248, 250, 252));
        keyField.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(180, 195, 210)),
                BorderFactory.createEmptyBorder(6, 10, 6, 10)
        ));
        c.gridy = row++;
        content.add(keyField, c);

        JButton copyBtn = new JButton("کپی کد بازیابی");
        JButton saveBtn = new JButton("ذخیره در فایل متنی");
        copyBtn.addActionListener(e -> copyToClipboard());
        saveBtn.addActionListener(e -> saveToFile());

        JPanel actionRow = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 0));
        actionRow.add(copyBtn);
        actionRow.add(saveBtn);
        c.gridy = row++;
        content.add(actionRow, c);

        feedbackLabel.setForeground(new Color(0, 128, 64));
        feedbackLabel.setFont(feedbackLabel.getFont().deriveFont(Font.PLAIN, 12f));
        c.gridy = row++;
        content.add(feedbackLabel, c);

        ackCheckBox.setHorizontalAlignment(SwingConstants.RIGHT);
        ackCheckBox.addActionListener(e -> doneButton.setEnabled(ackCheckBox.isSelected()));
        c.gridy = row++;
        content.add(ackCheckBox, c);

        doneButton.setEnabled(false);
        doneButton.addActionListener(e -> attemptClose());
        JPanel bottomButtons = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 0));
        bottomButtons.add(doneButton);

        JPanel main = new JPanel(new BorderLayout(10, 12));
        main.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));
        main.add(content, BorderLayout.CENTER);
        main.add(bottomButtons, BorderLayout.SOUTH);

        setContentPane(main);
        getRootPane().setDefaultButton(doneButton);
        pack();
        setLocationRelativeTo(getParent());
        setAlwaysOnTop(true);
    }

    private void copyToClipboard() {
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(new String(recoveryKey)), null);
        feedbackLabel.setForeground(new Color(0, 128, 64));
        feedbackLabel.setText("کد بازیابی در حافظه موقت کپی شد.");
    }

    private void saveToFile() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("ذخیره کد بازیابی تنظیمات");
        chooser.setSelectedFile(new File("zafta-client-agent-recovery-key.txt"));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File target = chooser.getSelectedFile();
        try {
            String content = "Zafta Client-Agent - Settings Master Recovery Key\n"
                    + "Keep this file offline in a secure location and remove copies from shared computers.\n\n"
                    + "Recovery Key: " + new String(recoveryKey) + "\n";
            Files.writeString(target.toPath(), content, StandardCharsets.UTF_8);
            feedbackLabel.setForeground(new Color(0, 128, 64));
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
