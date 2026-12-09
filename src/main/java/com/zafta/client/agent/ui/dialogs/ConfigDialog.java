package com.zafta.client.agent.ui.dialogs;

import com.zafta.client.agent.config.AgentCredentialVaultService;
import com.zafta.client.agent.config.ApplicationSettings;
import com.zafta.client.agent.config.FallbackYamlConfigReader;

import javax.swing.*;
import java.awt.*;
import java.net.URI;
import java.util.Arrays;
import java.util.Optional;
import java.util.function.Consumer;

public class ConfigDialog extends JDialog {

    private final JTextField counterIdField = new JTextField();
    private final JTextField serverUrlField = new JTextField();
    private final JTextField clientIdField = new JTextField();
    private final JPasswordField clientSecretField = new JPasswordField();
    private final JLabel secretStatusLabel = new JLabel();

    private final FallbackYamlConfigReader configReader;
    private final AgentCredentialVaultService vaultService;
    private final Consumer<ApplicationSettings> onSave;
    private String initialCounterId = "";
    private String initialServerUrl = "http://localhost:6600";
    private String initialClientId = "";
    private boolean hasStoredSecret = false;

    public ConfigDialog(
            JFrame parent,
            FallbackYamlConfigReader configReader,
            Consumer<ApplicationSettings> onSave
    ) {
        this(parent, configReader, new AgentCredentialVaultService(), onSave);
    }

    public ConfigDialog(
            JFrame parent,
            FallbackYamlConfigReader configReader,
            AgentCredentialVaultService vaultService,
            Consumer<ApplicationSettings> onSave
    ) {
        super(parent, "تنظیمات سامانه", true);
        this.configReader = configReader;
        this.vaultService = vaultService;
        this.onSave = onSave;

        initUI();
        loadConfig();
    }

    private void initUI() {
        setResizable(false);

        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();

        c.insets = new Insets(5, 5, 5, 5);
        c.fill = GridBagConstraints.HORIZONTAL;

        // Counter ID
        c.gridx = 0; c.gridy = 0;
        counterIdField.setColumns(20);
        form.add(counterIdField, c);


        c.gridx = 1;
        form.add(new JLabel("شناسه باجه:"), c);

        // Server URL
        c.gridx = 0; c.gridy = 1;
        serverUrlField.setColumns(20);
        form.add(serverUrlField, c);

        c.gridx = 1;
        form.add(new JLabel("آدرس سرور:"), c);

        // Client ID (stored encrypted via DPAPI)
        c.gridx = 0; c.gridy = 2;
        clientIdField.setColumns(20);
        form.add(clientIdField, c);

        c.gridx = 1;
        form.add(new JLabel("شناسه کلاینت (Client ID):"), c);

        // Client Secret (masked input; encrypted via Windows DPAPI)
        c.gridx = 0; c.gridy = 3;
        clientSecretField.setColumns(20);
        form.add(clientSecretField, c);

        c.gridx = 1;
        form.add(new JLabel("کلید امنیتی جدید (Client Secret):"), c);

        // DPAPI Secret status note
        c.gridx = 0; c.gridy = 4; c.gridwidth = 2;
        secretStatusLabel.setHorizontalAlignment(SwingConstants.RIGHT);
        secretStatusLabel.setFont(secretStatusLabel.getFont().deriveFont(Font.PLAIN, 11f));
        form.add(secretStatusLabel, c);
        c.gridwidth = 1;

        JButton save = new JButton("ذخیره");
        JButton cancel = new JButton("انصراف");

        save.addActionListener(e -> saveConfig());
        cancel.addActionListener(e -> dispose());

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.CENTER));
        buttons.add(save);
        buttons.add(cancel);

        JPanel main = new JPanel(new BorderLayout(10, 10));
        main.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        main.add(form, BorderLayout.CENTER);
        main.add(buttons, BorderLayout.SOUTH);

        setContentPane(main);
        pack();
        setLocationRelativeTo(getParent());
        setAlwaysOnTop(true);
    }

    private void loadConfig() {
        ApplicationSettings fallbackSettings = configReader != null ? configReader.load() : null;
        String fallbackCounterId = fallbackSettings != null && fallbackSettings.getCounterId() != null
                ? fallbackSettings.getCounterId().trim()
                : "1";
        String fallbackServerUrl = fallbackSettings != null && fallbackSettings.getServerUrl() != null
                ? fallbackSettings.getServerUrl().trim()
                : "http://localhost:6600";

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
            this.initialClientId = fallbackSettings != null && fallbackSettings.getClientId() != null
                    ? fallbackSettings.getClientId().trim()
                    : "";
            this.hasStoredSecret = fallbackSettings != null && fallbackSettings.getClientSecret() != null
                    && !fallbackSettings.getClientSecret().isBlank();
        }

        counterIdField.setText(this.initialCounterId);
        serverUrlField.setText(extractHost(this.initialServerUrl));
        clientIdField.setText(this.initialClientId);
        clientSecretField.setText("");

        if (this.hasStoredSecret) {
            secretStatusLabel.setForeground(new Color(0, 128, 0));
            secretStatusLabel.setText("وضعیت کلید امنیتی: ذخیره شده با رمزنگاری Windows DPAPI (برای حفظ، خالی بگذارید)");
        } else {
            secretStatusLabel.setForeground(new Color(180, 90, 0));
            secretStatusLabel.setText("وضعیت کلید امنیتی: تنظیم نشده (شناسه و کلید کلاینت را وارد کنید)");
        }
        pack();
    }

    private void saveConfig() {
        String counterId = counterIdField.getText().trim();
        String serverHost = serverUrlField.getText().trim();
        String clientId = clientIdField.getText().trim();
        char[] rawSecret = clientSecretField.getPassword();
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
            DialogUtils.error(this, "شناسه کلاینت (Client ID) الزامی است");
            return;
        }
        if (!clientId.isEmpty() && newSecret.isEmpty() && !hasStoredSecret) {
            DialogUtils.error(this, "کلید امنیتی (Client Secret) برای اولین ثبت الزامی است");
            return;
        }

        int port = extractPort(this.initialServerUrl);
        String cleanHost = serverHost.replaceFirst("^https?://", "");
        String fullUrl = "http://" + cleanHost + ":" + port;
        boolean counterIdChanged = !counterId.equals(this.initialCounterId);
        boolean serverUrlChanged = !fullUrl.equals(this.initialServerUrl);

        boolean confirmed = DialogUtils.confirm(
                this,
                "تأیید تغییرات",
                "آیا نسبت به اعمال تنظیمات جدید بر روی نرم افزار اطمینان دارید؟"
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
