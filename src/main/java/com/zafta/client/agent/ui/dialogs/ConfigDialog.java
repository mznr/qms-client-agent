package com.zafta.client.agent.ui.dialogs;

import com.zafta.client.agent.config.AgentCredentialVaultService;
import com.zafta.client.agent.config.ApplicationSettings;
import com.zafta.client.agent.config.YamlConfigService;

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

    private final YamlConfigService configService;
    private final AgentCredentialVaultService vaultService;
    private final Consumer<ApplicationSettings> onSave;
    private String initialClientId = "";
    private boolean hasStoredSecret = false;

    public ConfigDialog(
            JFrame parent,
            YamlConfigService configService,
            Consumer<ApplicationSettings> onSave
    ) {
        this(parent, configService, new AgentCredentialVaultService(), onSave);
    }

    public ConfigDialog(
            JFrame parent,
            YamlConfigService configService,
            AgentCredentialVaultService vaultService,
            Consumer<ApplicationSettings> onSave
    ) {
        super(parent, "تنظیمات سامانه", true);
        this.configService = configService;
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
        ApplicationSettings settings = configService.load();
        if (settings == null) {
            JOptionPane.showMessageDialog(
                    this,
                    "خطا در بارگذاری تنظیمات",
                    "خطا",
                    JOptionPane.ERROR_MESSAGE
            );
            return;
        }

        counterIdField.setText(settings.getCounterId());
        serverUrlField.setText(extractHost(settings.getServerUrl()));

        Optional<AgentCredentialVaultService.LoadedCredentials> vaultCreds = vaultService.loadCredentials();
        if (vaultCreds.isPresent()) {
            AgentCredentialVaultService.LoadedCredentials creds = vaultCreds.get();
            this.initialClientId = creds.clientId() != null ? creds.clientId().trim() : "";
            this.hasStoredSecret = creds.clientSecret() != null && !creds.clientSecret().isBlank();
            clientIdField.setText(this.initialClientId);
        } else {
            this.initialClientId = settings.getClientId() != null ? settings.getClientId().trim() : "";
            this.hasStoredSecret = settings.getClientSecret() != null && !settings.getClientSecret().isBlank();
            if (!this.initialClientId.isEmpty()) {
                clientIdField.setText(this.initialClientId);
            }
        }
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
        String serverUrl = serverUrlField.getText().trim();
        String clientId = clientIdField.getText().trim();
        char[] rawSecret = clientSecretField.getPassword();
        String newSecret = new String(rawSecret).trim();
        Arrays.fill(rawSecret, '\0');

        if (counterId.isEmpty() || serverUrl.isEmpty()) {
            DialogUtils.error(this, "شناسه باجه و آدرس سرور الزامی هستند");
            return;
        }

        boolean credentialsRequested = !clientId.equals(initialClientId) || !newSecret.isEmpty();
        if (!newSecret.isEmpty() && clientId.isEmpty()) {
            DialogUtils.error(this, "شناسه کلاینت (Client ID) الزامی است");
            return;
        }
        if (!clientId.isEmpty() && newSecret.isEmpty() && !hasStoredSecret) {
            DialogUtils.error(this, "کلید امنیتی (Client Secret) برای اولین ثبت الزامی است");
            return;
        }

        ApplicationSettings oldSettings = configService.load();
        int port = oldSettings != null ? extractPort(oldSettings.getServerUrl()) : 6600;
        String fullUrl =
                "http://" + serverUrl + ":" + port;
        boolean yamlChanged = oldSettings == null
                || !counterId.equals(oldSettings.getCounterId())
                || !fullUrl.equals(oldSettings.getServerUrl());

        /*if (counterId.equals(oldSettings.getCounterId())
                && fullUrl.equals(oldSettings.getServerUrl())) {
            return;
        }*/

        boolean confirmed = DialogUtils.confirm(
                this,
                "تأیید تغییرات",
                "آیا نسبت به اعمال تنظیمات جدید بر روی نرم افزار اطمینان دارید؟"
        );

        if (!confirmed) {
            return;
        }

        if (yamlChanged) {
            try {
                configService.save(counterId, fullUrl);
            } catch (Exception ex) {
                DialogUtils.error(
                        this,
                        "خطا در ذخیره شناسه باجه یا آدرس سرور در application.yml (ممکن است نیاز به دسترسی Administrator باشد): "
                                + ex.getMessage()
                );
                return;
            }
        }

        ApplicationSettings updated = new ApplicationSettings();
        updated.setCounterId(counterId);
        updated.setServerUrl(fullUrl);
        updated.setYamlSettingsChanged(yamlChanged);

        if (credentialsRequested && !clientId.isEmpty()) {
            try {
                AgentCredentialVaultService.LoadedCredentials saved =
                        vaultService.saveUserCredentialsPreservingSecret(
                                clientId,
                                newSecret,
                                oldSettings != null ? oldSettings.getClientSecret() : null
                        );
                updated.setClientId(saved.clientId());
                updated.setClientSecret(saved.clientSecret());
                updated.setCredentialsUpdated(true);
            } catch (Exception ex) {
                DialogUtils.error(this, "خطا در ذخیره رمزنگاری‌شده اعتبارنامه: " + ex.getMessage());
                return;
            }
        }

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
