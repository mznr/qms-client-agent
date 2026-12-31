package com.zafta.client.agent.ui.dialogs;

import com.zafta.client.agent.config.AgentCredentialVaultService;
import com.zafta.client.agent.config.ApplicationSettings;
import com.zafta.client.agent.ui.AppFonts;
import com.zafta.client.agent.ui.theme.AppTheme;
import com.zafta.client.agent.ui.theme.DialogChrome;
import com.zafta.client.agent.ui.theme.VectorIcons;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.net.URI;
import java.util.Arrays;
import java.util.Optional;
import java.util.function.Consumer;

public class ConfigDialog extends JDialog {

    private static final String MASKED_PLACEHOLDER = "\u2022\u2022\u2022\u2022\u2022\u2022\u2022\u2022\u2022\u2022\u2022\u2022";
    private static final char PASSWORD_ECHO_CHAR = '\u2022';

    private final JTextField counterIdField = new JTextField();
    private final JTextField serverUrlField = new JTextField();
    private final JTextField clientIdField = new JTextField();
    private final JPasswordField clientSecretField = new JPasswordField();
    private final JCheckBox showSecretBox = new JCheckBox("نمایش کلید امنیتی جدید");
    private final JLabel secretStatusLabel = new JLabel();

    private final AgentCredentialVaultService vaultService;
    private final Consumer<ApplicationSettings> onSave;
    private final boolean restartAlreadyPending;
    private String initialCounterId = "";
    private String initialServerUrl = "http://localhost:6600";
    private String initialClientId = "";
    private boolean hasStoredSecret = false;
    private boolean secretEdited = false;
    private boolean suppressSecretListeners = false;

    public ConfigDialog(
            JFrame parent,
            Consumer<ApplicationSettings> onSave
    ) {
        this(parent, new AgentCredentialVaultService(), false, onSave);
    }

    public ConfigDialog(
            JFrame parent,
            AgentCredentialVaultService vaultService,
            Consumer<ApplicationSettings> onSave
    ) {
        this(parent, vaultService, false, onSave);
    }

    public ConfigDialog(
            JFrame parent,
            AgentCredentialVaultService vaultService,
            boolean restartAlreadyPending,
            Consumer<ApplicationSettings> onSave
    ) {
        super(parent, "تنظیمات سامانه", true);
        this.vaultService = vaultService;
        this.restartAlreadyPending = restartAlreadyPending;
        this.onSave = onSave;

        initUI();
        bindMaskedSecretBehavior();
        loadConfig();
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

        // Counter ID
        c.gridx = 0; c.gridy = 0; c.weightx = 1.0;
        counterIdField.setColumns(20);
        counterIdField.setFont(AppFonts.MONO.deriveFont(12.5f));
        form.add(counterIdField, c);

        c.gridx = 1; c.weightx = 0.0;
        JLabel counterIdLabel = new JLabel("شناسه باجه (نیازمند ری‌استارت):", SwingConstants.RIGHT);
        counterIdLabel.setFont(labelFont);
        counterIdLabel.setForeground(labelColor);
        counterIdLabel.setToolTipText("تغییر شناسه باجه برای همگام‌سازی نمایشگر و سرویس نیازمند راه‌اندازی مجدد است");
        form.add(counterIdLabel, c);

        // Server URL
        c.gridx = 0; c.gridy = 1; c.weightx = 1.0;
        serverUrlField.setColumns(20);
        serverUrlField.setFont(AppFonts.MONO.deriveFont(12.5f));
        form.add(serverUrlField, c);

        c.gridx = 1; c.weightx = 0.0;
        JLabel serverUrlLabel = new JLabel("آدرس سرور:", SwingConstants.RIGHT);
        serverUrlLabel.setFont(labelFont);
        serverUrlLabel.setForeground(labelColor);
        form.add(serverUrlLabel, c);

        // Client ID (stored encrypted via DPAPI)
        c.gridx = 0; c.gridy = 2; c.weightx = 1.0;
        clientIdField.setColumns(20);
        clientIdField.setFont(AppFonts.MONO.deriveFont(12.5f));
        form.add(clientIdField, c);

        c.gridx = 1; c.weightx = 0.0;
        JLabel clientIdLabel = new JLabel("شناسه کلاینت:", SwingConstants.RIGHT);
        clientIdLabel.setFont(labelFont);
        clientIdLabel.setForeground(labelColor);
        form.add(clientIdLabel, c);

        // Client Secret (masked input; encrypted via Windows DPAPI)
        c.gridx = 0; c.gridy = 3; c.weightx = 1.0;
        clientSecretField.setColumns(20);
        clientSecretField.setEchoChar(PASSWORD_ECHO_CHAR);
        form.add(clientSecretField, c);

        c.gridx = 1; c.weightx = 0.0;
        JLabel secretLabel = new JLabel("کلید امنیتی:", SwingConstants.RIGHT);
        secretLabel.setFont(labelFont);
        secretLabel.setForeground(labelColor);
        form.add(secretLabel, c);

        // Reveal toggle (applies ONLY to newly entered secret, never saved placeholder)
        c.gridx = 0; c.gridy = 4; c.gridwidth = 2; c.weightx = 1.0;
        showSecretBox.setOpaque(false);
        showSecretBox.setForeground(AppTheme.textMuted());
        showSecretBox.setComponentOrientation(ComponentOrientation.RIGHT_TO_LEFT);
        showSecretBox.setHorizontalAlignment(SwingConstants.RIGHT);
        showSecretBox.setFont(AppFonts.PERSIAN.deriveFont(12f));
        showSecretBox.addActionListener(e -> refreshSecretFieldEcho());
        form.add(showSecretBox, c);
        c.gridwidth = 1;

        // DPAPI Secret status note
        c.gridx = 0; c.gridy = 5; c.gridwidth = 2;
        secretStatusLabel.setHorizontalAlignment(SwingConstants.RIGHT);
        secretStatusLabel.setFont(AppFonts.PERSIAN.deriveFont(11.5f));
        form.add(secretStatusLabel, c);
        c.gridwidth = 1;

        JButton save = new JButton("ذخیره");
        save.setFont(AppFonts.PERSIAN_BOLD.deriveFont(12f));
        save.setBackground(AppTheme.primary());
        save.setForeground(Color.WHITE);
        save.setFocusPainted(false);
        save.setIcon(VectorIcons.shield(15, Color.WHITE));
        save.setIconTextGap(6);

        JButton cancel = new JButton("انصراف");
        cancel.setFont(AppFonts.PERSIAN.deriveFont(12f));

        save.addActionListener(e -> saveConfig());
        cancel.addActionListener(e -> dispose());

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 0));
        buttons.setOpaque(false);
        buttons.setBorder(BorderFactory.createEmptyBorder(8, 16, 14, 16));
        buttons.add(save);
        buttons.add(cancel);

        JPanel body = new JPanel(new BorderLayout(0, 8));
        body.setBackground(AppTheme.bg());
        body.setBorder(BorderFactory.createEmptyBorder(14, 18, 4, 18));

        JLabel behaviorNote = new JLabel(
                restartAlreadyPending
                        ? "<html><div style='text-align:right;width:360px;'><b>توجه:</b> تغییرات قبلی هنوز با راه‌اندازی مجدد برنامه اعمال نشده‌اند. تغییر آدرس سرور و اعتبارنامه فوری است ولی تغییر شناسه باجه نیازمند راه‌اندازی مجدد برنامه می‌باشد.</div></html>"
                        : "<html><div style='text-align:right;width:360px;'>تغییر آدرس سرور و اعتبارنامه بلافاصله اعمال می‌شود؛ تغییر <b>شناسه باجه</b> نیازمند راه‌اندازی مجدد برنامه است.</div></html>",
                SwingConstants.RIGHT
        );
        behaviorNote.setFont(AppFonts.PERSIAN.deriveFont(11.5f));
        behaviorNote.setOpaque(true);
        if (restartAlreadyPending) {
            behaviorNote.setBackground(AppTheme.isDark() ? AppTheme.WARNING_DARK_BG : AppTheme.WARNING_LIGHT_BG);
            behaviorNote.setForeground(AppTheme.isDark() ? AppTheme.WARNING_TEXT_DARK : new Color(0x92400E));
            behaviorNote.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(AppTheme.WARNING),
                    BorderFactory.createEmptyBorder(8, 10, 8, 10)
            ));
        } else {
            behaviorNote.setBackground(AppTheme.elevated());
            behaviorNote.setForeground(AppTheme.textMuted());
            behaviorNote.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(AppTheme.border()),
                    BorderFactory.createEmptyBorder(8, 10, 8, 10)
            ));
        }
        body.add(behaviorNote, BorderLayout.NORTH);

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
                "تنظیمات سامانه",
                "ذخیره امن اعتبارنامه با Windows DPAPI",
                VectorIcons.settings(20, Color.WHITE)
        ), BorderLayout.NORTH);
        main.add(body, BorderLayout.CENTER);
        main.add(buttons, BorderLayout.SOUTH);

        setContentPane(main);
        getRootPane().setDefaultButton(save);
        pack();
        setLocationRelativeTo(getParent());
        setAlwaysOnTop(true);
    }

    private void loadConfig() {
        String fallbackCounterId = "1";
        String fallbackServerUrl = "http://localhost:6600";

        Optional<AgentCredentialVaultService.LoadedCredentials> vaultCreds = vaultService.loadCredentials();
        if (vaultCreds.isPresent()) {
            AgentCredentialVaultService.LoadedCredentials creds = vaultCreds.get();
            this.initialCounterId = creds.counterId() != null && !creds.counterId().isBlank()
                    ? creds.counterId().trim()
                    : fallbackCounterId;
            this.initialServerUrl = creds.serverUrl() != null && !creds.serverUrl().isBlank()
                    ? creds.serverUrl().trim()
                    : fallbackServerUrl;
            this.initialClientId = creds.clientId() != null ? creds.clientId().trim() : "";
            this.hasStoredSecret = creds.clientSecret() != null && !creds.clientSecret().isBlank();
        } else {
            this.initialCounterId = fallbackCounterId;
            this.initialServerUrl = fallbackServerUrl;
            this.initialClientId = "";
            this.hasStoredSecret = false;
        }

        counterIdField.setText(this.initialCounterId);
        serverUrlField.setText(extractHost(this.initialServerUrl));
        clientIdField.setText(this.initialClientId);

        suppressSecretListeners = true;
        try {
            clientSecretField.setText(this.hasStoredSecret ? MASKED_PLACEHOLDER : "");
            this.secretEdited = !this.hasStoredSecret;
            this.showSecretBox.setSelected(false);
        } finally {
            suppressSecretListeners = false;
        }
        refreshSecretFieldEcho();

        if (this.hasStoredSecret) {
            secretStatusLabel.setForeground(AppTheme.isDark() ? AppTheme.SUCCESS_TEXT_DARK : new Color(0x166534));
            secretStatusLabel.setText("وضعیت کلید امنیتی: ذخیره شده (برای حفظ مقدار فعلی، فیلد را تغییر ندهید)");
        } else {
            secretStatusLabel.setForeground(AppTheme.isDark() ? AppTheme.WARNING_TEXT_DARK : new Color(0x9A3412));
            secretStatusLabel.setText("وضعیت کلید امنیتی: تنظیم نشده (شناسه و کلید کلاینت را وارد کنید)");
        }
        pack();
    }

    private void bindMaskedSecretBehavior() {
        clientSecretField.getDocument().addDocumentListener(new DocumentListener() {
            private void onEdit() {
                if (!suppressSecretListeners) {
                    secretEdited = true;
                    refreshSecretFieldEcho();
                }
            }

            @Override
            public void insertUpdate(DocumentEvent e) {
                onEdit();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                onEdit();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                onEdit();
            }
        });

        clientSecretField.addFocusListener(new FocusAdapter() {
            @Override
            public void focusGained(FocusEvent e) {
                if (hasStoredSecret && !secretEdited) {
                    suppressSecretListeners = true;
                    clientSecretField.setText("");
                    suppressSecretListeners = false;
                }
            }

            @Override
            public void focusLost(FocusEvent e) {
                if (hasStoredSecret && clientSecretField.getPassword().length == 0) {
                    suppressSecretListeners = true;
                    clientSecretField.setText(MASKED_PLACEHOLDER);
                    secretEdited = false;
                    suppressSecretListeners = false;
                    refreshSecretFieldEcho();
                }
            }
        });
    }

    private void refreshSecretFieldEcho() {
        boolean canReveal = secretEdited || !hasStoredSecret;
        boolean reveal = showSecretBox.isSelected() && canReveal;
        clientSecretField.setEchoChar(reveal ? (char) 0 : PASSWORD_ECHO_CHAR);
    }

    private void saveConfig() {
        String counterId = counterIdField.getText().trim();
        String serverHost = serverUrlField.getText().trim();
        String clientId = clientIdField.getText().trim();
        char[] rawSecret = (hasStoredSecret && !secretEdited)
                ? new char[0]
                : clientSecretField.getPassword();
        String newSecret = new String(rawSecret).trim();
        Arrays.fill(rawSecret, '\0');

        if (counterId.isEmpty() || serverHost.isEmpty()) {
            DialogUtils.error(this, "شناسه باجه و آدرس سرور الزامی هستند");
            return;
        }
        try {
            if (Integer.parseInt(counterId) <= 0) {
                DialogUtils.error(this, "شناسه باجه باید یک عدد صحیح مثبت باشد");
                return;
            }
        } catch (NumberFormatException ex) {
            DialogUtils.error(this, "شناسه باجه باید یک عدد صحیح مثبت باشد");
            return;
        }

        boolean credentialsChanged = !clientId.equals(initialClientId) || !newSecret.isEmpty();
        if (!newSecret.isEmpty() && clientId.isEmpty()) {
            DialogUtils.error(this, "شناسه کلاینت الزامی است");
            return;
        }
        if (!clientId.isEmpty() && newSecret.isEmpty() && !hasStoredSecret) {
            DialogUtils.error(this, "کلید امنیتی برای اولین ثبت الزامی است");
            return;
        }

        int port = extractPort(this.initialServerUrl);
        String cleanHost = serverHost.replaceFirst("^https?://", "");
        String fullUrl = "http://" + cleanHost + ":" + port;
        boolean counterIdChanged = !counterId.equals(this.initialCounterId);
        boolean serverUrlChanged = !fullUrl.equals(this.initialServerUrl);

        String confirmMsg = counterIdChanged
                ? "تغییر شناسه باجه برای اعمال کامل نیازمند راه‌اندازی مجدد برنامه است.\nآیا نسبت به ذخیره تنظیمات جدید اطمینان دارید؟"
                : "آیا نسبت به اعمال تنظیمات جدید بر روی نرم افزار اطمینان دارید؟";

        boolean confirmed = DialogUtils.confirm(
                this,
                "تأیید تغییرات",
                confirmMsg
        );

        if (!confirmed) {
            return;
        }

        AgentCredentialVaultService.LoadedCredentials saved;
        try {
            saved = vaultService.saveUserSettings(
                    counterId,
                    fullUrl,
                    clientId,
                    newSecret,
                    null
            );
        } catch (Exception ex) {
            DialogUtils.error(this, "خطا در ذخیره تنظیمات رمزنگاری‌شده در DPAPI: " + ex.getMessage());
            return;
        }

        ApplicationSettings updated = new ApplicationSettings();
        updated.setCounterId(saved.counterId());
        updated.setServerUrl(saved.serverUrl());
        updated.setClientId(saved.clientId());
        updated.setClientSecret(saved.clientSecret());
        updated.setCredentialsUpdated(credentialsChanged && !saved.clientId().isBlank());
        updated.setCounterIdChanged(counterIdChanged);
        updated.setServerUrlChanged(serverUrlChanged);

        if (onSave != null) {
            onSave.accept(updated);
        }

        dispose();
    }

    private String extractHost(String fullUrl) {
        if (fullUrl == null) return "";
        try {
            URI uri = new URI(fullUrl);
            return uri.getHost();
        } catch (Exception e) {
            return "";
        }
    }

    private int extractPort(String fullUrl) {
        try {
            URI uri = new URI(fullUrl);
            return uri.getPort() > 0 ? uri.getPort() : 6600;
        } catch (Exception e) {
            return 6600;
        }
    }
}
