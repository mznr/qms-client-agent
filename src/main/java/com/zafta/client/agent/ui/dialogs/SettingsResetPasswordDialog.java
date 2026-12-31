package com.zafta.client.agent.ui.dialogs;

import com.zafta.client.agent.config.SettingsPasswordVaultService;
import com.zafta.client.agent.ui.AppFonts;
import com.zafta.client.agent.ui.theme.AppTheme;
import com.zafta.client.agent.ui.theme.DialogChrome;
import com.zafta.client.agent.ui.theme.VectorIcons;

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
        form.setOpaque(false);
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(6, 8, 6, 8);
        c.fill = GridBagConstraints.HORIZONTAL;

        Font labelFont = AppFonts.PERSIAN_BOLD.deriveFont(12f);
        Color labelColor = AppTheme.text();

        int row = 0;
        JLabel introLabel = new JLabel(
                "<html><div style='text-align:right;width:350px;line-height:1.5;'>کد بازیابی ۲۵ کاراکتری خود را وارد کرده و رمز عبور جدید را تعیین نمایید. پس از بازنشانی، کد بازیابی جدیدی صادر خواهد شد.</div></html>",
                SwingConstants.RIGHT
        );
        introLabel.setFont(AppFonts.PERSIAN.deriveFont(12f));
        introLabel.setForeground(AppTheme.isDark() ? AppTheme.SLATE_CYAN : AppTheme.DEEP_BLUE);
        c.gridx = 0;
        c.gridy = row++;
        c.gridwidth = 2;
        form.add(introLabel, c);
        c.gridwidth = 1;

        c.gridx = 0; c.gridy = row; c.weightx = 1.0;
        recoveryKeyField.setFont(AppFonts.MONO.deriveFont(12.5f));
        form.add(recoveryKeyField, c);
        c.gridx = 1; c.weightx = 0.0;
        JLabel keyLabel = new JLabel("کد بازیابی اصلی:", SwingConstants.RIGHT);
        keyLabel.setFont(labelFont);
        keyLabel.setForeground(labelColor);
        form.add(keyLabel, c);
        row++;

        c.gridx = 0; c.gridy = row; c.weightx = 1.0;
        form.add(newPasswordField, c);
        c.gridx = 1; c.weightx = 0.0;
        JLabel newLabel = new JLabel("رمز عبور جدید:", SwingConstants.RIGHT);
        newLabel.setFont(labelFont);
        newLabel.setForeground(labelColor);
        form.add(newLabel, c);
        row++;

        c.gridx = 0; c.gridy = row; c.weightx = 1.0;
        form.add(confirmPasswordField, c);
        c.gridx = 1; c.weightx = 0.0;
        JLabel confirmLabel = new JLabel("تکرار رمز عبور جدید:", SwingConstants.RIGHT);
        confirmLabel.setFont(labelFont);
        confirmLabel.setForeground(labelColor);
        form.add(confirmLabel, c);
        row++;

        JCheckBox showPasswords = new JCheckBox("نمایش رمز عبور");
        showPasswords.setOpaque(false);
        showPasswords.setForeground(AppTheme.textMuted());
        showPasswords.setComponentOrientation(ComponentOrientation.RIGHT_TO_LEFT);
        showPasswords.setHorizontalAlignment(SwingConstants.RIGHT);
        showPasswords.setFont(AppFonts.PERSIAN.deriveFont(12f));
        showPasswords.addActionListener(e -> {
            char echo = showPasswords.isSelected() ? (char) 0 : defaultEcho;
            newPasswordField.setEchoChar(echo);
            confirmPasswordField.setEchoChar(echo);
        });
        c.gridx = 0;
        c.gridy = row++;
        c.gridwidth = 2;
        form.add(showPasswords, c);

        statusLabel.setFont(AppFonts.PERSIAN.deriveFont(12f));
        c.gridy = row;
        form.add(statusLabel, c);

        resetBtn.setFont(AppFonts.PERSIAN_BOLD.deriveFont(12f));
        resetBtn.setBackground(AppTheme.primary());
        resetBtn.setForeground(Color.WHITE);
        resetBtn.setFocusPainted(false);
        JButton cancelBtn = new JButton("انصراف");
        cancelBtn.setFont(AppFonts.PERSIAN.deriveFont(12f));
        resetBtn.addActionListener(e -> submitReset());
        cancelBtn.addActionListener(e -> dispose());

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 0));
        buttons.setOpaque(false);
        buttons.setBorder(BorderFactory.createEmptyBorder(8, 16, 14, 16));
        buttons.add(resetBtn);
        buttons.add(cancelBtn);

        JPanel body = new JPanel(new BorderLayout());
        body.setBackground(AppTheme.bg());
        body.setBorder(BorderFactory.createEmptyBorder(14, 18, 4, 18));
        JPanel card = new JPanel(new BorderLayout());
        card.setBackground(AppTheme.surface());
        card.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(AppTheme.border()),
                BorderFactory.createEmptyBorder(12, 14, 12, 14)
        ));
        card.add(form, BorderLayout.CENTER);
        body.add(card, BorderLayout.CENTER);

        JPanel main = new JPanel(new BorderLayout());
        main.setBackground(AppTheme.bg());
        main.add(DialogChrome.createGradientBanner(
                "بازیابی و بازنشانی رمز عبور",
                "احراز هویت با کد بازیابی اصلی و صدور کد جدید",
                VectorIcons.shield(20, Color.WHITE)
        ), BorderLayout.NORTH);
        main.add(body, BorderLayout.CENTER);
        main.add(buttons, BorderLayout.SOUTH);

        setContentPane(main);
        getRootPane().setDefaultButton(resetBtn);
        pack();
        setLocationRelativeTo(getParent());
        setAlwaysOnTop(true);
    }

    private void refreshStatus() {
        SettingsPasswordVaultService.SettingsAuthStatus status = passwordService.getAuthStatus();
        Color dangerFg = AppTheme.isDark() ? AppTheme.DANGER_TEXT_DARK : AppTheme.DANGER;
        Color warnFg = AppTheme.isDark() ? AppTheme.WARNING_TEXT_DARK : new Color(0x9A3412);
        if (!status.hasRecoveryKey()) {
            statusLabel.setForeground(dangerFg);
            statusLabel.setText(wrapStatusHtml("برای این نصب کد بازیابی ثبت نشده است. از اسکریپت مدیر سیستم استفاده کنید."));
            setInputsEnabled(false);
            return;
        }
        if (status.recoveryHardLocked()) {
            statusLabel.setForeground(dangerFg);
            statusLabel.setText(wrapStatusHtml("بازیابی به دلیل تلاش‌های ناموفق مسدود شد. با مدیر سیستم تماس بگیرید."));
            setInputsEnabled(false);
            return;
        }
        if (status.remainingRecoveryLockoutSeconds() > 0L) {
            statusLabel.setForeground(warnFg);
            statusLabel.setText(wrapStatusHtml("محدودیت موقت: لطفاً " + status.remainingRecoveryLockoutSeconds() + " ثانیه صبر کنید."));
            setInputsEnabled(false);
            return;
        }
        setInputsEnabled(true);
        if (status.recoveryFailedAttempts() > 0) {
            statusLabel.setForeground(warnFg);
            statusLabel.setText(wrapStatusHtml("تلاش باقی‌مانده برای کد بازیابی: " + status.remainingRecoveryAttempts()));
        } else {
            statusLabel.setText(" ");
        }
    }

    private static String wrapStatusHtml(String text) {
        return "<html><body dir='rtl' style='direction:rtl;text-align:right;width:330px;line-height:1.45;'>"
                + text + "</body></html>";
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
