package com.zafta.client.agent.ui.dialogs;

import com.zafta.client.agent.config.SettingsPasswordVaultService;

import javax.swing.*;
import java.awt.*;
import java.util.Arrays;

/**
 * Allows an operator who forgot the Settings access password to reset it
 * using the Master Recovery Key, enforcing recovery-key rate limits and rotating the key.
 */
public class SettingsResetPasswordDialog extends JDialog {

    private final SettingsPasswordVaultService passwordService;
    private final String contextIdentifier;
    private final JTextField recoveryKeyField = new JTextField(26);
    private final JPasswordField newPasswordField = new JPasswordField(20);
    private final JPasswordField confirmPasswordField = new JPasswordField(20);
    private final JLabel statusLabel = new JLabel(" ", SwingConstants.RIGHT);
    private final JButton resetBtn = new JButton("بازنشانی رمز عبور");
    private final Timer countdownTimer;
    private boolean resetSucceeded = false;

    public SettingsResetPasswordDialog(
            Window parent,
            SettingsPasswordVaultService passwordService,
            String contextIdentifier) {
        super(parent, "بازیابی و بازنشانی رمز عبور تنظیمات", ModalityType.APPLICATION_MODAL);
        this.passwordService = passwordService;
        this.contextIdentifier = contextIdentifier;
        this.countdownTimer = new Timer(1000, e -> refreshStatus());
        initUI();
        refreshStatus();
        countdownTimer.start();
    }

    public boolean isResetSucceeded() {
        return resetSucceeded;
    }

    private void initUI() {
        setResizable(false);
        char defaultEcho = newPasswordField.getEchoChar();

        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(5, 6, 5, 6);
        c.fill = GridBagConstraints.HORIZONTAL;

        int row = 0;
        JLabel introLabel = new JLabel(
                "<html><div style='text-align:right;width:340px;'>کد بازیابی ۲۵ کاراکتری خود را وارد کرده و رمز عبور جدید را تعیین نمایید. پس از بازنشانی، کد بازیابی جدیدی صادر خواهد شد.</div></html>",
                SwingConstants.RIGHT
        );
        introLabel.setForeground(new Color(0, 90, 156));
        c.gridx = 0;
        c.gridy = row++;
        c.gridwidth = 2;
        form.add(introLabel, c);
        c.gridwidth = 1;

        c.gridx = 0; c.gridy = row; c.weightx = 1.0;
        form.add(recoveryKeyField, c);
        c.gridx = 1; c.weightx = 0.0;
        form.add(new JLabel("کد بازیابی اصلی:", SwingConstants.RIGHT), c);
        row++;

        c.gridx = 0; c.gridy = row; c.weightx = 1.0;
        form.add(newPasswordField, c);
        c.gridx = 1; c.weightx = 0.0;
        form.add(new JLabel("رمز عبور جدید:", SwingConstants.RIGHT), c);
        row++;

        c.gridx = 0; c.gridy = row; c.weightx = 1.0;
        form.add(confirmPasswordField, c);
        c.gridx = 1; c.weightx = 0.0;
        form.add(new JLabel("تکرار رمز عبور جدید:", SwingConstants.RIGHT), c);
        row++;

        JCheckBox showPasswords = new JCheckBox("نمایش رمز عبور");
        showPasswords.setHorizontalAlignment(SwingConstants.RIGHT);
        showPasswords.setFont(showPasswords.getFont().deriveFont(Font.PLAIN, 12f));
        showPasswords.addActionListener(e -> {
            char echo = showPasswords.isSelected() ? (char) 0 : defaultEcho;
            newPasswordField.setEchoChar(echo);
            confirmPasswordField.setEchoChar(echo);
        });
        c.gridx = 0;
        c.gridy = row++;
        c.gridwidth = 2;
        form.add(showPasswords, c);

        statusLabel.setFont(statusLabel.getFont().deriveFont(Font.PLAIN, 12f));
        c.gridy = row;
        form.add(statusLabel, c);

        JButton cancelBtn = new JButton("انصراف");
        resetBtn.addActionListener(e -> submitReset());
        cancelBtn.addActionListener(e -> dispose());

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 0));
        buttons.add(resetBtn);
        buttons.add(cancelBtn);

        JPanel main = new JPanel(new BorderLayout(10, 10));
        main.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
        main.add(form, BorderLayout.CENTER);
        main.add(buttons, BorderLayout.SOUTH);

        setContentPane(main);
        getRootPane().setDefaultButton(resetBtn);
        pack();
        setLocationRelativeTo(getParent());
        setAlwaysOnTop(true);
    }

    private void refreshStatus() {
        SettingsPasswordVaultService.SettingsAuthStatus status = passwordService.getAuthStatus();
        if (!status.hasRecoveryKey()) {
            statusLabel.setForeground(new Color(180, 35, 24));
            statusLabel.setText("برای این نصب کد بازیابی ثبت نشده است. از اسکریپت مدیر سیستم استفاده کنید.");
            setInputsEnabled(false);
            return;
        }
        if (status.recoveryHardLocked()) {
            statusLabel.setForeground(new Color(180, 35, 24));
            statusLabel.setText("بازیابی به دلیل تلاش‌های ناموفق مسدود شد. با مدیر سیستم تماس بگیرید.");
            setInputsEnabled(false);
            return;
        }
        if (status.remainingRecoveryLockoutSeconds() > 0L) {
            statusLabel.setForeground(new Color(180, 100, 0));
            statusLabel.setText("محدودیت موقت: لطفاً " + status.remainingRecoveryLockoutSeconds() + " ثانیه صبر کنید.");
            setInputsEnabled(false);
            return;
        }
        setInputsEnabled(true);
        if (status.recoveryFailedAttempts() > 0) {
            statusLabel.setForeground(new Color(180, 100, 0));
            statusLabel.setText("تلاش باقی‌مانده برای کد بازیابی: " + status.remainingRecoveryAttempts());
        } else {
            statusLabel.setText(" ");
        }
    }

    private void setInputsEnabled(boolean enabled) {
        recoveryKeyField.setEnabled(enabled);
        newPasswordField.setEnabled(enabled);
        confirmPasswordField.setEnabled(enabled);
        resetBtn.setEnabled(enabled);
    }

    private void submitReset() {
        char[] recoveryKey = recoveryKeyField.getText().toCharArray();
        char[] newPw = newPasswordField.getPassword();
        char[] confirmPw = confirmPasswordField.getPassword();
        char[] rotatedKey = null;
        try {
            rotatedKey = passwordService.resetPasswordWithRecoveryKey(recoveryKey, newPw, confirmPw, contextIdentifier);
            RecoveryKeyDialog keyDialog = new RecoveryKeyDialog(
                    this,
                    rotatedKey,
                    "رمز عبور با موفقیت بازنشانی شد. کد بازیابی جدید را حتماً در محل امن ذخیره نمایید."
            );
            keyDialog.setVisible(true);
            this.resetSucceeded = true;
            dispose();
        } catch (IllegalArgumentException | IllegalStateException ex) {
            refreshStatus();
            DialogUtils.error(this, ex.getMessage());
        } catch (Exception ex) {
            DialogUtils.error(this, "خطا در بازنشانی رمز عبور: " + ex.getMessage());
        } finally {
            Arrays.fill(recoveryKey, '\0');
            Arrays.fill(newPw, '\0');
            Arrays.fill(confirmPw, '\0');
            if (rotatedKey != null) {
                Arrays.fill(rotatedKey, '\0');
            }
        }
    }

    @Override
    public void dispose() {
        countdownTimer.stop();
        super.dispose();
    }
}
