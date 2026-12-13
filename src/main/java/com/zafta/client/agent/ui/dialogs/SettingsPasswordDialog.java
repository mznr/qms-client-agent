package com.zafta.client.agent.ui.dialogs;

import com.zafta.client.agent.config.SettingsPasswordVaultService;

import javax.swing.*;
import java.awt.*;
import java.util.Arrays;

/**
 * Modal dialog allowing operators or admins to either initialize or rotate
 * the DPAPI-protected Settings access password.
 */
public class SettingsPasswordDialog extends JDialog {

    public enum Mode {
        SETUP,
        CHANGE
    }

    private final Mode mode;
    private final SettingsPasswordVaultService passwordService;
    private final String contextIdentifier;
    private final String introMessage;

    private final JPasswordField currentPasswordField = new JPasswordField(20);
    private final JPasswordField newPasswordField = new JPasswordField(20);
    private final JPasswordField confirmPasswordField = new JPasswordField(20);
    private final char defaultEcho;

    private boolean succeeded = false;
    private boolean recoveredInstead = false;
    private char[] generatedRecoveryKey = null;

    public SettingsPasswordDialog(
            JFrame parent,
            Mode mode,
            SettingsPasswordVaultService passwordService,
            String contextIdentifier,
            String introMessage) {
        super(parent, mode == Mode.SETUP ? "تعیین رمز عبور تنظیمات" : "تغییر رمز عبور تنظیمات", true);
        this.mode = mode;
        this.passwordService = passwordService;
        this.contextIdentifier = contextIdentifier;
        this.introMessage = introMessage;
        this.defaultEcho = newPasswordField.getEchoChar();

        initUI();
    }

    public boolean isSucceeded() {
        return succeeded;
    }

    public boolean isRecoveredInstead() {
        return recoveredInstead;
    }

    public char[] consumeGeneratedRecoveryKey() {
        if (generatedRecoveryKey == null) {
            return null;
        }
        char[] copy = generatedRecoveryKey.clone();
        Arrays.fill(generatedRecoveryKey, '\0');
        generatedRecoveryKey = null;
        return copy;
    }

    private void initUI() {
        setResizable(false);

        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(5, 6, 5, 6);
        c.fill = GridBagConstraints.HORIZONTAL;

        int row = 0;
        if (introMessage != null && !introMessage.isBlank()) {
            JLabel introLabel = new JLabel(introMessage, SwingConstants.RIGHT);
            introLabel.setForeground(new Color(0, 90, 156));
            c.gridx = 0;
            c.gridy = row++;
            c.gridwidth = 2;
            form.add(introLabel, c);
            c.gridwidth = 1;
        }

        if (mode == Mode.CHANGE) {
            c.gridx = 0;
            c.gridy = row;
            form.add(currentPasswordField, c);

            c.gridx = 1;
            form.add(new JLabel("رمز عبور فعلی:"), c);
            row++;
        }

        c.gridx = 0;
        c.gridy = row;
        form.add(newPasswordField, c);

        c.gridx = 1;
        form.add(new JLabel("رمز عبور جدید:"), c);
        row++;

        c.gridx = 0;
        c.gridy = row;
        form.add(confirmPasswordField, c);

        c.gridx = 1;
        form.add(new JLabel("تکرار رمز عبور جدید:"), c);
        row++;

        JCheckBox showPasswords = new JCheckBox("نمایش رمز عبور");
        showPasswords.setHorizontalAlignment(SwingConstants.RIGHT);
        showPasswords.setFont(showPasswords.getFont().deriveFont(Font.PLAIN, 12f));
        showPasswords.addActionListener(e -> {
            char echo = showPasswords.isSelected() ? (char) 0 : defaultEcho;
            currentPasswordField.setEchoChar(echo);
            newPasswordField.setEchoChar(echo);
            confirmPasswordField.setEchoChar(echo);
        });
        c.gridx = 0;
        c.gridy = row++;
        c.gridwidth = 2;
        form.add(showPasswords, c);

        JLabel hintLabel = new JLabel(
                "<html><div style='text-align:right;width:320px;'>حداقل ۸ کاراکتر انگلیسی بدون فاصله، شامل حرف بزرگ (A-Z)، حرف کوچک (a-z)، عدد (0-9) و کاراکتر خاص (مانند !@#$%) و بدون الگوهای تکراری یا متوالی.</div></html>",
                SwingConstants.RIGHT
        );
        hintLabel.setForeground(new Color(95, 95, 95));
        hintLabel.setFont(hintLabel.getFont().deriveFont(Font.PLAIN, 11f));
        c.gridx = 0;
        c.gridy = row;
        c.gridwidth = 2;
        form.add(hintLabel, c);

        JButton saveBtn = new JButton("ذخیره");
        JButton cancelBtn = new JButton("انصراف");
        saveBtn.addActionListener(e -> submit());
        cancelBtn.addActionListener(e -> dispose());

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.CENTER));
        buttons.add(saveBtn);
        if (mode == Mode.CHANGE) {
            JButton forgotBtn = new JButton("فراموشی رمز فعلی؟");
            forgotBtn.addActionListener(e -> openForgotFlow());
            buttons.add(forgotBtn);
        }
        buttons.add(cancelBtn);

        JPanel main = new JPanel(new BorderLayout(10, 10));
        main.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
        main.add(form, BorderLayout.CENTER);
        main.add(buttons, BorderLayout.SOUTH);

        setContentPane(main);
        getRootPane().setDefaultButton(saveBtn);
        pack();
        setLocationRelativeTo(getParent());
        setAlwaysOnTop(true);
    }

    private void openForgotFlow() {
        SettingsPasswordVaultService.SettingsAuthStatus status = passwordService.getAuthStatus();
        if (!status.hasRecoveryKey()) {
            DialogUtils.info(
                    this,
                    "برای این نصب کد بازیابی ثبت نشده است. از اسکریپت مدیر سیستم استفاده نمایید:\ndeploy\\set-agent-credentials.ps1 -ResetSettingsPassword"
            );
            return;
        }
        SettingsResetPasswordDialog resetDialog = new SettingsResetPasswordDialog(
                this,
                passwordService,
                contextIdentifier
        );
        resetDialog.setVisible(true);
        if (resetDialog.isResetSucceeded()) {
            this.succeeded = true;
            this.recoveredInstead = true;
            dispose();
        }
    }

    private void submit() {
        char[] current = currentPasswordField.getPassword();
        char[] next = newPasswordField.getPassword();
        char[] confirm = confirmPasswordField.getPassword();
        try {
            if (mode == Mode.SETUP) {
                this.generatedRecoveryKey = passwordService.setInitialPassword(next, confirm, contextIdentifier);
            } else {
                this.generatedRecoveryKey = passwordService.changePassword(current, next, confirm, contextIdentifier);
            }
            this.succeeded = true;
            dispose();
        } catch (IllegalArgumentException | IllegalStateException ex) {
            DialogUtils.error(this, ex.getMessage());
        } catch (Exception ex) {
            DialogUtils.error(this, "خطا در ذخیره رمز عبور: " + ex.getMessage());
        } finally {
            Arrays.fill(current, '\0');
            Arrays.fill(next, '\0');
            Arrays.fill(confirm, '\0');
        }
    }

    @Override
    public void dispose() {
        if (!succeeded && generatedRecoveryKey != null) {
            Arrays.fill(generatedRecoveryKey, '\0');
            generatedRecoveryKey = null;
        }
        super.dispose();
    }
}
