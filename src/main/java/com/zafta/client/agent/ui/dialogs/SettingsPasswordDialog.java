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
        form.setOpaque(false);
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(6, 8, 6, 8);
        c.fill = GridBagConstraints.HORIZONTAL;

        Font labelFont = AppFonts.PERSIAN_BOLD.deriveFont(12f);
        Color labelColor = AppTheme.text();

        int row = 0;
        if (introMessage != null && !introMessage.isBlank()) {
            JLabel introLabel = new JLabel(introMessage, SwingConstants.RIGHT);
            introLabel.setFont(AppFonts.PERSIAN.deriveFont(12f));
            introLabel.setForeground(AppTheme.isDark() ? AppTheme.SLATE_CYAN : AppTheme.DEEP_BLUE);
            c.gridx = 0;
            c.gridy = row++;
            c.gridwidth = 2;
            form.add(introLabel, c);
            c.gridwidth = 1;
        }

        if (mode == Mode.CHANGE) {
            c.gridx = 0;
            c.gridy = row;
            c.weightx = 1.0;
            form.add(currentPasswordField, c);

            c.gridx = 1;
            c.weightx = 0.0;
            JLabel currentLabel = new JLabel("رمز عبور فعلی:", SwingConstants.RIGHT);
            currentLabel.setFont(labelFont);
            currentLabel.setForeground(labelColor);
            form.add(currentLabel, c);
            row++;
        }

        c.gridx = 0;
        c.gridy = row;
        c.weightx = 1.0;
        form.add(newPasswordField, c);

        c.gridx = 1;
        c.weightx = 0.0;
        JLabel newLabel = new JLabel("رمز عبور جدید:", SwingConstants.RIGHT);
        newLabel.setFont(labelFont);
        newLabel.setForeground(labelColor);
        form.add(newLabel, c);
        row++;

        c.gridx = 0;
        c.gridy = row;
        c.weightx = 1.0;
        form.add(confirmPasswordField, c);

        c.gridx = 1;
        c.weightx = 0.0;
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
            currentPasswordField.setEchoChar(echo);
            newPasswordField.setEchoChar(echo);
            confirmPasswordField.setEchoChar(echo);
        });
        c.gridx = 0;
        c.gridy = row++;
        c.gridwidth = 2;
        form.add(showPasswords, c);

        JLabel hintLabel = new JLabel(
                "<html><div style='text-align:right;width:330px;line-height:1.5;'>حداقل ۸ کاراکتر انگلیسی بدون فاصله، شامل حرف بزرگ (A-Z)، حرف کوچک (a-z)، عدد (0-9) و کاراکتر خاص (مانند !@#$%) و بدون الگوهای تکراری یا متوالی.</div></html>",
                SwingConstants.RIGHT
        );
        hintLabel.setForeground(AppTheme.textMuted());
        hintLabel.setFont(AppFonts.PERSIAN.deriveFont(11f));
        c.gridx = 0;
        c.gridy = row;
        c.gridwidth = 2;
        form.add(hintLabel, c);

        JButton saveBtn = new JButton("ذخیره");
        saveBtn.setFont(AppFonts.PERSIAN_BOLD.deriveFont(12f));
        saveBtn.setBackground(AppTheme.primary());
        saveBtn.setForeground(Color.WHITE);
        saveBtn.setFocusPainted(false);
        JButton cancelBtn = new JButton("انصراف");
        cancelBtn.setFont(AppFonts.PERSIAN.deriveFont(12f));
        saveBtn.addActionListener(e -> submit());
        cancelBtn.addActionListener(e -> dispose());

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 0));
        buttons.setOpaque(false);
        buttons.setBorder(BorderFactory.createEmptyBorder(8, 16, 14, 16));
        buttons.add(saveBtn);
        if (mode == Mode.CHANGE) {
            JButton forgotBtn = new JButton("فراموشی رمز فعلی؟");
            forgotBtn.setFont(AppFonts.PERSIAN.deriveFont(12f));
            forgotBtn.addActionListener(e -> openForgotFlow());
            buttons.add(forgotBtn);
        }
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

        String bannerTitle = mode == Mode.SETUP ? "تعیین رمز عبور تنظیمات" : "تغییر رمز عبور تنظیمات";
        String bannerSub = mode == Mode.SETUP
                ? "ایجاد رمز عبور محافظت‌شده با Windows DPAPI"
                : "به‌روزرسانی رمز عبور و صدور کد بازیابی جدید";

        JPanel main = new JPanel(new BorderLayout());
        main.setBackground(AppTheme.bg());
        main.add(DialogChrome.createGradientBanner(
                bannerTitle,
                bannerSub,
                VectorIcons.lock(20, Color.WHITE)
        ), BorderLayout.NORTH);
        main.add(body, BorderLayout.CENTER);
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
