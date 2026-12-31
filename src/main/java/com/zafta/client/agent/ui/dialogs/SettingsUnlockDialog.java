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
 * Password verification dialog protecting access to client-agent Settings,
 * supporting persisted escalating lockouts and Forgot-Password recovery.
 */
public class SettingsUnlockDialog extends JDialog {

    private final SettingsPasswordVaultService passwordService;
    private final String contextIdentifier;
    private final JPasswordField passwordField = new JPasswordField(20);
    private final JLabel statusLabel = new JLabel(" ", SwingConstants.RIGHT);
    private final JButton okBtn = new JButton("تأیید");
    private final JButton forgotBtn = new JButton("فراموشی رمز عبور؟");
    private final Timer countdownTimer;

    private boolean unlocked = false;
    private boolean unlockedViaRecovery = false;
    private char[] verifiedPasswordCopy = null;

    public SettingsUnlockDialog(
            Window parent,
            SettingsPasswordVaultService passwordService,
            String contextIdentifier) {
        super(parent, "احراز هویت", ModalityType.APPLICATION_MODAL);
        this.passwordService = passwordService;
        this.contextIdentifier = contextIdentifier;
        this.countdownTimer = new Timer(1000, e -> refreshLockoutState());
        initUI();
        refreshLockoutState();
        countdownTimer.start();
    }

    public boolean isUnlocked() {
        return unlocked;
    }

    public boolean isUnlockedViaRecovery() {
        return unlockedViaRecovery;
    }

    public char[] consumeVerifiedPasswordCopy() {
        if (verifiedPasswordCopy == null) {
            return null;
        }
        char[] copy = verifiedPasswordCopy.clone();
        Arrays.fill(verifiedPasswordCopy, '\0');
        verifiedPasswordCopy = null;
        return copy;
    }

    private void initUI() {
        setResizable(false);
        char defaultEcho = passwordField.getEchoChar();

        JPanel form = new JPanel(new GridBagLayout());
        form.setOpaque(false);
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(6, 8, 6, 8);
        c.fill = GridBagConstraints.HORIZONTAL;

        c.gridx = 0;
        c.gridy = 0;
        c.weightx = 1.0;
        form.add(passwordField, c);

        c.gridx = 1;
        c.weightx = 0.0;
        JLabel pwLabel = new JLabel("رمز عبور تنظیمات:", SwingConstants.RIGHT);
        pwLabel.setFont(AppFonts.PERSIAN_BOLD.deriveFont(12f));
        pwLabel.setForeground(AppTheme.text());
        form.add(pwLabel, c);

        JCheckBox showPasswordBox = new JCheckBox("نمایش رمز عبور");
        showPasswordBox.setOpaque(false);
        showPasswordBox.setForeground(AppTheme.textMuted());
        showPasswordBox.setComponentOrientation(ComponentOrientation.RIGHT_TO_LEFT);
        showPasswordBox.setHorizontalAlignment(SwingConstants.RIGHT);
        showPasswordBox.setFont(AppFonts.PERSIAN.deriveFont(12f));
        showPasswordBox.addActionListener(e -> passwordField.setEchoChar(
                showPasswordBox.isSelected() ? (char) 0 : defaultEcho
        ));
        c.gridx = 0;
        c.gridy = 1;
        c.gridwidth = 2;
        c.weightx = 1.0;
        form.add(showPasswordBox, c);

        statusLabel.setFont(AppFonts.PERSIAN.deriveFont(12f));
        c.gridy = 2;
        form.add(statusLabel, c);

        okBtn.setFont(AppFonts.PERSIAN_BOLD.deriveFont(12f));
        okBtn.setBackground(AppTheme.primary());
        okBtn.setForeground(Color.WHITE);
        okBtn.setFocusPainted(false);
        forgotBtn.setFont(AppFonts.PERSIAN.deriveFont(12f));
        JButton cancelBtn = new JButton("انصراف");
        cancelBtn.setFont(AppFonts.PERSIAN.deriveFont(12f));
        okBtn.addActionListener(e -> verify());
        forgotBtn.addActionListener(e -> openForgotPasswordFlow());
        cancelBtn.addActionListener(e -> dispose());

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 0));
        buttons.setOpaque(false);
        buttons.setBorder(BorderFactory.createEmptyBorder(8, 16, 14, 16));
        buttons.add(okBtn);
        buttons.add(forgotBtn);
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
                "احراز هویت تنظیمات",
                "برای دسترسی به تنظیمات باجه رمز عبور را وارد کنید",
                VectorIcons.lock(20, Color.WHITE)
        ), BorderLayout.NORTH);
        main.add(body, BorderLayout.CENTER);
        main.add(buttons, BorderLayout.SOUTH);

        setContentPane(main);
        getRootPane().setDefaultButton(okBtn);
        pack();
        setLocationRelativeTo(getParent());
        setAlwaysOnTop(true);
    }

    private void refreshLockoutState() {
        SettingsPasswordVaultService.SettingsAuthStatus status = passwordService.getAuthStatus();
        Color dangerFg = AppTheme.isDark() ? AppTheme.DANGER_TEXT_DARK : AppTheme.DANGER;
        Color warnFg = AppTheme.isDark() ? AppTheme.WARNING_TEXT_DARK : new Color(0x9A3412);
        if (status.hardLocked()) {
            passwordField.setEnabled(false);
            okBtn.setEnabled(false);
            statusLabel.setForeground(dangerFg);
            statusLabel.setText(wrapStatusHtml("ورود با رمز به دلیل تلاش‌های ناموفق مسدود شده است. از «فراموشی رمز عبور؟» استفاده کنید."));
            forgotBtn.setEnabled(!status.recoveryHardLocked());
            return;
        }
        if (status.remainingLockoutSeconds() > 0L) {
            passwordField.setEnabled(false);
            okBtn.setEnabled(false);
            statusLabel.setForeground(warnFg);
            statusLabel.setText(wrapStatusHtml("تعداد تلاش ناموفق زیاد بوده است. لطفاً " + status.remainingLockoutSeconds() + " ثانیه صبر کنید."));
            forgotBtn.setEnabled(!status.recoveryHardLocked());
            return;
        }
        passwordField.setEnabled(true);
        okBtn.setEnabled(true);
        forgotBtn.setEnabled(!status.recoveryHardLocked());
        if (status.failedAttempts() > 0) {
            statusLabel.setForeground(warnFg);
            statusLabel.setText(wrapStatusHtml("تلاش باقی‌مانده تا محدودیت: " + status.remainingAttemptsBeforeCooldown()
                    + " (مسدودسازی دائم پس از " + status.remainingAttemptsBeforeHardLock() + " خطا)"));
        } else {
            statusLabel.setText(" ");
        }
    }

    private static String wrapStatusHtml(String text) {
        return "<html><body dir='rtl' style='direction:rtl;text-align:right;width:330px;line-height:1.45;'>"
                + text + "</body></html>";
    }

    private void openForgotPasswordFlow() {
        SettingsPasswordVaultService.SettingsAuthStatus status = passwordService.getAuthStatus();
        if (!status.hasRecoveryKey()) {
            DialogUtils.info(
                    this,
                    "برای این نصب کد بازیابی ثبت نشده است. برای بازنشانی رمز عبور از اسکریپت مدیر سیستم استفاده نمایید:\ndeploy\\set-agent-credentials.ps1 -ResetSettingsPassword"
            );
            return;
        }
        if (status.recoveryHardLocked()) {
            DialogUtils.error(
                    this,
                    "بازیابی با کد به دلیل تلاش‌های ناموفق متعدد مسدود شده است. از اسکریپت مدیر سیستم استفاده کنید."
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
            this.unlocked = true;
            this.unlockedViaRecovery = true;
            dispose();
        } else {
            refreshLockoutState();
        }
    }

    private void verify() {
        SettingsPasswordVaultService.SettingsAuthStatus before = passwordService.getAuthStatus();
        if (before.hardLocked()) {
            refreshLockoutState();
            DialogUtils.error(this, "ورود با رمز عبور به دلیل تلاش‌های ناموفق مسدود شده است. از «فراموشی رمز عبور؟» استفاده نمایید.");
            return;
        }
        if (before.remainingLockoutSeconds() > 0L) {
            refreshLockoutState();
            DialogUtils.error(this, "تعداد تلاش ناموفق زیاد بوده است. لطفاً " + before.remainingLockoutSeconds() + " ثانیه صبر کنید.");
            return;
        }
        char[] entered = passwordField.getPassword();
        if (entered.length == 0) {
            DialogUtils.error(this, "وارد کردن رمز عبور الزامی است");
            return;
        }
        try {
            if (passwordService.verifyPassword(entered)) {
                this.unlocked = true;
                this.unlockedViaRecovery = false;
                if (!passwordService.hasRecoveryKeyConfigured()) {
                    this.verifiedPasswordCopy = entered.clone();
                }
                dispose();
            } else {
                refreshLockoutState();
                SettingsPasswordVaultService.SettingsAuthStatus after = passwordService.getAuthStatus();
                String msg;
                if (after.hardLocked()) {
                    msg = "رمز عبور اشتباه است. دسترسی رمز عبور به دلیل تلاش‌های ناموفق متعدد مسدود شد. از «فراموشی رمز عبور؟» استفاده کنید.";
                } else if (after.remainingLockoutSeconds() > 0L) {
                    msg = "رمز عبور اشتباه است. دسترسی برای " + after.remainingLockoutSeconds() + " ثانیه محدود شد.";
                } else {
                    msg = "رمز عبور اشتباه است (" + after.remainingAttemptsBeforeCooldown() + " تلاش تا محدودیت موقت)";
                }
                DialogUtils.error(this, msg);
                passwordField.selectAll();
                passwordField.requestFocusInWindow();
            }
        } finally {
            Arrays.fill(entered, '\0');
        }
    }

    @Override
    public void dispose() {
        countdownTimer.stop();
        if (!unlocked && verifiedPasswordCopy != null) {
            Arrays.fill(verifiedPasswordCopy, '\0');
            verifiedPasswordCopy = null;
        }
        super.dispose();
    }
}
