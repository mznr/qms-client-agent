package com.zafta.client.agent.ui;

import com.zafta.client.agent.ClientAgentApplication;
import com.zafta.client.agent.MyGuiApp;
import com.zafta.client.agent.config.AgentCredentialVaultService;
import com.zafta.client.agent.config.AgentRuntimeSettingsService;
import com.zafta.client.agent.config.SettingsPasswordVaultService;
import com.zafta.client.agent.models.counter.DisplayType;
import com.zafta.client.agent.services.AgentTokenService;
import com.zafta.client.agent.services.ClientServiceRunner;
import com.zafta.client.agent.services.CounterHIDDisplayService;
import com.zafta.client.agent.services.QMSAgentService;
import com.zafta.client.agent.system.AppMetadata;
import com.zafta.client.agent.system.ConsoleRedirect;
import com.zafta.client.agent.system.SingleInstanceLock;
import com.zafta.client.agent.ui.dialogs.ConfigDialog;
import com.zafta.client.agent.ui.dialogs.DialogUtils;
import com.zafta.client.agent.ui.dialogs.HelpDialog;
import com.zafta.client.agent.ui.dialogs.RecoveryKeyDialog;
import com.zafta.client.agent.ui.dialogs.SettingsPasswordDialog;
import com.zafta.client.agent.ui.dialogs.SettingsUnlockDialog;
import org.springframework.context.ConfigurableApplicationContext;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.net.URL;
import java.util.Arrays;
import java.util.prefs.Preferences;

public class MainFrame {

    private final JFrame frame = new JFrame("نرم افزار فراخوان باجه");
    private final JTextArea logArea = new JTextArea();
    private TrayManager trayManager;

    private JCheckBox showLogCheck;
    private JScrollPane logScroll;
    private JLabel connectionStatusLabel;
    private JLabel authStatusLabel;
    private JLabel counterStatusLabel;
    private JSeparator displayIdSeparator;
    private JLabel displayIdStatusLabel;
    private JButton settingsPasswordBtn;

    private final SettingsPasswordVaultService settingsPasswordService = new SettingsPasswordVaultService();
    private final AgentCredentialVaultService credentialVaultService = new AgentCredentialVaultService();

    private ImageIcon connectedIcon;
    private ImageIcon disconnectedIcon;
    private ImageIcon noTokenIcon;
    private ImageIcon tokenNotVerifiedIcon;
    private ImageIcon tokenVerifiedIcon;

    public MainFrame() {
        initUI();
        installTray();
        SplashScreen splash = SplashScreen.getSplashScreen();
        if (splash != null) {
            splash.close();
        }
        startServices();
    }

    private void initUI() {
        restoreWindowSize();
        logArea.setEditable(false);
        logArea.setBackground(Color.BLACK);
        logArea.setForeground(Color.GREEN);

        Image logo = loadLogo();
        frame.setIconImage(logo);



        JButton configBtn = new JButton(loadIcon("settings.png", 18, 18));
        configBtn.setText("تنظیمات");
        configBtn.setToolTipText("تنظیمات");

        settingsPasswordBtn = new JButton(loadIcon("secured.png", 18, 18));
        updateSettingsPasswordButtonLabel();

        JButton helpBtn = new JButton(loadIcon("help.png", 18, 18));
        helpBtn.setText("راهنمای کلیدها");
        helpBtn.setToolTipText("راهنما");


        JButton exitBtn = new JButton(loadIcon("exit.png", 18, 18));
        exitBtn.setText("خروج از برنامه");
        exitBtn.setToolTipText("خروج");



        configBtn.setMnemonic(KeyEvent.VK_S); // Alt+S
        helpBtn.setMnemonic(KeyEvent.VK_H);   // Alt+H
        exitBtn.setMnemonic(KeyEvent.VK_X);



        logScroll = new JScrollPane(logArea);

        JButton clearLogBtn = new JButton(loadIcon("erase.png", 16, 16));
        clearLogBtn.setText("پاکسازی لاگ");
        clearLogBtn.setToolTipText("پاک کردن لاگ");
        clearLogBtn.addActionListener(e -> logArea.setText(""));

        showLogCheck = new JCheckBox("نمایش لاگ", true);
        showLogCheck.addActionListener(e -> toggleLogVisibility());


        helpBtn.addActionListener(e -> {
            configBtn.setEnabled(false);
            helpBtn.setEnabled(false);

            new HelpDialog(frame).setVisible(true);

            configBtn.setEnabled(true);
            helpBtn.setEnabled(true);
        });


        exitBtn.addActionListener(e -> {
            if (DialogUtils.confirm(frame, "خروج", "آیا نسبت به خروج از نرم افزار فراخوان باجه اطمینان دارید؟")) {
                SingleInstanceLock.release();
                System.exit(0);
            }
        });


        settingsPasswordBtn.addActionListener(e -> {
            configBtn.setEnabled(false);
            settingsPasswordBtn.setEnabled(false);
            helpBtn.setEnabled(false);
            try {
                boolean configured = settingsPasswordService.isPasswordConfigured();
                SettingsPasswordDialog dialog = new SettingsPasswordDialog(
                        frame,
                        configured ? SettingsPasswordDialog.Mode.CHANGE : SettingsPasswordDialog.Mode.SETUP,
                        settingsPasswordService,
                        resolveContextIdentifier(),
                        null
                );
                dialog.setVisible(true);
                if (dialog.isSucceeded()) {
                    updateSettingsPasswordButtonLabel();
                    if (!dialog.isRecoveredInstead()) {
                        showRecoveryKeyIfPresent(
                                dialog.consumeGeneratedRecoveryKey(),
                                configured
                                        ? "رمز عبور تنظیمات تغییر یافت و کد بازیابی جدید صادر شد. لطفاً کد جدید را در محل امن ذخیره نمایید."
                                        : "رمز عبور تنظیمات با موفقیت ذخیره شد. این کد بازیابی را برای مواقع فراموشی رمز عبور در محل امن ذخیره نمایید."
                        );
                    }
                    DialogUtils.info(
                            frame,
                            configured
                                    ? "رمز عبور دسترسی به تنظیمات با موفقیت تغییر یافت."
                                    : "رمز عبور دسترسی به تنظیمات ذخیره شد."
                    );
                }
            } finally {
                configBtn.setEnabled(true);
                settingsPasswordBtn.setEnabled(true);
                helpBtn.setEnabled(true);
            }
        });

        configBtn.addActionListener(e -> {
            if (!settingsPasswordService.isPasswordConfigured()) {
                SettingsPasswordDialog setupDialog = new SettingsPasswordDialog(
                        frame,
                        SettingsPasswordDialog.Mode.SETUP,
                        settingsPasswordService,
                        resolveContextIdentifier(),
                        "برای دسترسی و حفاظت از تنظیمات، ابتدا رمز عبور تعیین نمایید."
                );
                setupDialog.setVisible(true);
                updateSettingsPasswordButtonLabel();
                if (!setupDialog.isSucceeded()) {
                    return;
                }
                showRecoveryKeyIfPresent(
                        setupDialog.consumeGeneratedRecoveryKey(),
                        "رمز عبور تنظیمات با موفقیت تعیین شد. این کد بازیابی را برای مواقع فراموشی رمز عبور در محل امن ذخیره نمایید."
                );
            } else {
                SettingsUnlockDialog unlockDialog = new SettingsUnlockDialog(
                        frame,
                        settingsPasswordService,
                        resolveContextIdentifier()
                );
                unlockDialog.setVisible(true);
                if (!unlockDialog.isUnlocked()) {
                    return;
                }
                updateSettingsPasswordButtonLabel();
                if (!unlockDialog.isUnlockedViaRecovery() && !settingsPasswordService.hasRecoveryKeyConfigured()) {
                    char[] verifiedPw = unlockDialog.consumeVerifiedPasswordCopy();
                    if (verifiedPw != null) {
                        try {
                            char[] upgradedKey = settingsPasswordService.generateRecoveryKeyForExistingRecord(verifiedPw);
                            showRecoveryKeyIfPresent(
                                    upgradedKey,
                                    "قابلیت بازیابی رمز عبور فعال شد. این کد بازیابی اصلی را برای مواقع فراموشی رمز عبور در محل امن ذخیره نمایید."
                            );
                        } catch (Exception ex) {
                            System.err.println("[Settings] Recovery key migration warning: " + ex.getMessage());
                        } finally {
                            Arrays.fill(verifiedPw, '\0');
                        }
                    }
                }
            }

            configBtn.setEnabled(false);
            settingsPasswordBtn.setEnabled(false);
            helpBtn.setEnabled(false);

            new ConfigDialog(
                    frame,
                    credentialVaultService,
                    updated -> {
                        boolean liveReloadApplied = false;
                        try {
                            ConfigurableApplicationContext ctx = ClientAgentApplication.getContext();
                            if (ctx != null && ctx.isActive()) {
                                int newCounterId = Integer.parseInt(updated.getCounterId());
                                ctx.getBean(AgentRuntimeSettingsService.class).applyRuntimeUpdate(
                                        newCounterId,
                                        updated.getServerUrl(),
                                        updated.getClientId(),
                                        updated.getClientSecret()
                                );
                                if (updated.isCounterIdChanged()) {
                                    ctx.getBean(CounterHIDDisplayService.class).updateCounterId(newCounterId);
                                }
                                if (updated.isServerUrlChanged() || updated.isCredentialsUpdated()) {
                                    ctx.getBean(AgentTokenService.class).reloadConfiguration(
                                            updated.isServerUrlChanged() ? updated.getServerUrl() : null,
                                            updated.getClientId(),
                                            updated.getClientSecret()
                                    );
                                }
                                ctx.getBean(QMSAgentService.class).reloadRuntimeConfiguration(
                                        newCounterId,
                                        updated.isCounterIdChanged() || updated.isServerUrlChanged()
                                );
                                liveReloadApplied = true;
                            }
                        } catch (Exception ignored) {
                            // Credentials/settings are already persisted in DPAPI vault for next boot.
                        } finally {
                            updated.setClientSecret(null);
                        }

                        if (updated.getCounterId() != null && !updated.getCounterId().isBlank() && counterStatusLabel != null) {
                            counterStatusLabel.setText("باجه " + updated.getCounterId().trim());
                        }
                        AppNotifier.notify(
                                "ذخیره",
                                liveReloadApplied
                                        ? "تنظیمات و اعتبارنامه با امنیت DPAPI ذخیره و به صورت زنده اعمال شد"
                                        : "تنظیمات با امنیت DPAPI ذخیره شد",
                                TrayIcon.MessageType.INFO
                        );
                        if (!liveReloadApplied && (updated.isCounterIdChanged() || updated.isServerUrlChanged())) {
                            DialogUtils.info(
                                    frame,
                                    "تنظیمات ذخیره شد. برای اعمال کامل، برنامه را یکبار بسته و مجدداً اجرا نمایید."
                            );
                        }
                    }
            ).setVisible(true);

            configBtn.setEnabled(true);
            settingsPasswordBtn.setEnabled(true);
            helpBtn.setEnabled(true);
        });


        connectedIcon = loadIcon("connected.png", 28, 28);
        disconnectedIcon = loadIcon("disconnected.png", 28, 28);
        noTokenIcon = loadIcon("no_token.png", 28, 28);
        tokenNotVerifiedIcon = loadIcon("token_not_verified.png", 28, 28);
        tokenVerifiedIcon = loadIcon("token_verified.png", 28, 28);

        connectionStatusLabel = new JLabel("در حال بررسی اتصال سرور", disconnectedIcon, SwingConstants.RIGHT);
        connectionStatusLabel.setToolTipText("وضعیت اتصال به سرور سامانه نوبت‌دهی");

        authStatusLabel = new JLabel("وضعیت احراز هویت باجه", noTokenIcon, SwingConstants.RIGHT);
        authStatusLabel.setToolTipText("وضعیت اتصال و اعتبارنامه کلاینت باجه");

        counterStatusLabel = new JLabel("باجه " + resolveInitialCounterId(), SwingConstants.RIGHT);
        counterStatusLabel.setFont(counterStatusLabel.getFont().deriveFont(Font.BOLD));
        counterStatusLabel.setToolTipText("شناسه باجه فعال");

        displayIdSeparator = new JSeparator(SwingConstants.VERTICAL);
        displayIdSeparator.setPreferredSize(new Dimension(2, 22));
        displayIdSeparator.setVisible(false);

        displayIdStatusLabel = new JLabel("", SwingConstants.RIGHT);
        displayIdStatusLabel.setFont(displayIdStatusLabel.getFont().deriveFont(Font.BOLD));
        displayIdStatusLabel.setToolTipText("شناسه داخلی نمایشگر ماتریسی HID باجه");
        displayIdStatusLabel.setVisible(false);

        JPanel statusPanel = new JPanel(new FlowLayout(FlowLayout.CENTER, 12, 4));
        statusPanel.add(authStatusLabel);
        JSeparator statusSeparator = new JSeparator(SwingConstants.VERTICAL);
        statusSeparator.setPreferredSize(new Dimension(2, 22));
        statusPanel.add(statusSeparator);
        statusPanel.add(connectionStatusLabel);
        JSeparator counterSeparator = new JSeparator(SwingConstants.VERTICAL);
        counterSeparator.setPreferredSize(new Dimension(2, 22));
        statusPanel.add(counterSeparator);
        statusPanel.add(counterStatusLabel);
        statusPanel.add(displayIdSeparator);
        statusPanel.add(displayIdStatusLabel);

        //frame.add(new JScrollPane(logArea), BorderLayout.CENTER);
        frame.add(createLogPanel(), BorderLayout.CENTER);

        JPanel bottomPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 5));
        bottomPanel.add(showLogCheck);
        bottomPanel.add(clearLogBtn);
        bottomPanel.add(new JSeparator(SwingConstants.VERTICAL));

        bottomPanel.add(configBtn);
        bottomPanel.add(settingsPasswordBtn);
        bottomPanel.add(helpBtn);
        bottomPanel.add(exitBtn);

        JLabel versionLabel = new JLabel("V " + AppMetadata.getAppVersion());
        versionLabel.setFont(new Font("Consolas", Font.PLAIN, 11));
        versionLabel.setForeground(Color.GRAY);
        versionLabel.setBorder(BorderFactory.createEmptyBorder(0, 12, 0, 0));

        JPanel bottomRow = new JPanel(new BorderLayout());
        bottomRow.add(versionLabel, BorderLayout.WEST);
        bottomRow.add(bottomPanel, BorderLayout.CENTER);

        JPanel footerPanel = new JPanel();
        footerPanel.setLayout(new BoxLayout(footerPanel, BoxLayout.Y_AXIS));
        footerPanel.add(statusPanel);
        footerPanel.add(new JSeparator(SwingConstants.HORIZONTAL));
        footerPanel.add(bottomRow);
        frame.add(footerPanel, BorderLayout.SOUTH);
        //frame.add(exit, BorderLayout.SOUTH);

        int targetWidth = Math.max(920, footerPanel.getPreferredSize().width + 24);
        frame.setMinimumSize(new Dimension(targetWidth, 300));
        frame.setSize(Math.max(frame.getWidth(), targetWidth), Math.max(frame.getHeight(), 320));
        positionBottomRight();
        frame.setAlwaysOnTop(true);
        frame.setDefaultCloseOperation(JFrame.HIDE_ON_CLOSE);

        frame.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent e) {
                persistWindowSize();
                if (trayManager != null) {
                    trayManager.showMessage(
                            "سامانه نوبت دهی شرکت زفتا",
                            "نرم افزار باجه در پس زمینه در حال اجراست",
                            TrayIcon.MessageType.INFO
                    );
                }
            }
        });

        frame.getRootPane().registerKeyboardAction(
                e -> helpBtn.doClick(),
                KeyStroke.getKeyStroke(KeyEvent.VK_F1, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW
        );
    }

    private void positionBottomRight() {
        GraphicsConfiguration gc = frame.getGraphicsConfiguration();
        Rectangle bounds = gc.getBounds();
        Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(gc);

        int x = bounds.x + bounds.width - insets.right - frame.getWidth();
        int y = bounds.y + bounds.height - insets.bottom - frame.getHeight();

        frame.setLocation(x, y);
    }

    private void installTray() {
        trayManager = new TrayManager(frame);
        trayManager.install();

        AppNotifier.register(notification ->
                trayManager.showMessage(
                        notification.title(),
                        notification.message(),
                        notification.type()
                )
        );
        AppNotifier.registerAuthStatusListener(this::updateAuthStatusUI);
        AppNotifier.registerConnectionStatusListener(this::updateConnectionStatusUI);
        AppNotifier.registerCounterDisplayInfoListener(this::updateCounterDisplayInfoUI);

        trayManager.showMessage(
                "سامانه نوبت دهی شرکت زفتا",
                "نرم افزار باجه در حال اجراست",
                TrayIcon.MessageType.INFO
        );
    }

    private void updateAuthStatusUI(AppNotifier.AuthStatus status) {
        if (authStatusLabel == null || status == null) {
            return;
        }
        switch (status) {
            case MISSING_CREDENTIALS -> {
                authStatusLabel.setIcon(noTokenIcon);
                authStatusLabel.setText("اعتبارنامه باجه تنظیم نشده");
                authStatusLabel.setToolTipText("اعتبارنامه کلاینت باجه در تنظیمات (DPAPI) تعریف نشده است");
            }
            case AUTH_REJECTED -> {
                authStatusLabel.setIcon(tokenNotVerifiedIcon);
                authStatusLabel.setText("خطای احراز هویت باجه");
                authStatusLabel.setToolTipText("احراز هویت باجه توسط سرور رد شد (کد 401/403)");
            }
            case NETWORK_ERROR -> {
                authStatusLabel.setIcon(tokenNotVerifiedIcon);
                authStatusLabel.setText("خطای ارتباط با سرور احراز هویت");
                authStatusLabel.setToolTipText("امکان ارتباط با سرور برای دریافت توکن باجه وجود ندارد");
            }
            case UNVERIFIED -> {
                authStatusLabel.setIcon(tokenNotVerifiedIcon);
                authStatusLabel.setText("عدم امکان بررسی اعتبار توکن (قطع ارتباط)");
                authStatusLabel.setToolTipText("به دلیل قطع ارتباط با سرور، امکان بررسی اعتبار توکن وجود ندارد");
            }
            case AUTHENTICATED -> {
                authStatusLabel.setIcon(tokenVerifiedIcon);
                authStatusLabel.setText("احراز هویت باجه برقرار");
                authStatusLabel.setToolTipText("توکن احراز هویت باجه معتبر است");
            }
            case UNINITIALIZED -> {
                authStatusLabel.setIcon(noTokenIcon);
                authStatusLabel.setText("وضعیت احراز هویت باجه");
                authStatusLabel.setToolTipText("در حال بررسی وضعیت احراز هویت باجه");
            }
        }
        authStatusLabel.repaint();
        if (trayManager != null) {
            trayManager.updateAuthStatus(status);
        }
    }

    private void updateConnectionStatusUI(AppNotifier.ConnectionStatus status) {
        if (connectionStatusLabel == null || status == null) {
            return;
        }
        switch (status) {
            case CONNECTED -> {
                connectionStatusLabel.setIcon(connectedIcon);
                connectionStatusLabel.setText("متصل به سرور");
                connectionStatusLabel.setToolTipText("ارتباط با سرور سامانه نوبت‌دهی برقرار است");
            }
            case DISCONNECTED -> {
                connectionStatusLabel.setIcon(disconnectedIcon);
                connectionStatusLabel.setText("قطع ارتباط با سرور");
                connectionStatusLabel.setToolTipText("ارتباط با سرور سامانه نوبت‌دهی قطع شده است");
            }
            case UNINITIALIZED -> {
                connectionStatusLabel.setIcon(disconnectedIcon);
                connectionStatusLabel.setText("در حال بررسی اتصال سرور");
                connectionStatusLabel.setToolTipText("وضعیت اتصال به سرور سامانه نوبت‌دهی");
            }
        }
        connectionStatusLabel.repaint();
        if (trayManager != null) {
            trayManager.updateConnectionStatus(status);
        }
    }

    private void updateCounterDisplayInfoUI(AppNotifier.CounterDisplayInfo info) {
        if (displayIdStatusLabel == null || displayIdSeparator == null) {
            return;
        }
        boolean show = info != null
                && info.displayType() == DisplayType.DOT_MATRIX_HID
                && info.displayId() != null
                && info.displayId() > 0;
        if (show) {
            displayIdStatusLabel.setText("نمایشگر " + info.displayId());
            displayIdStatusLabel.setVisible(true);
            displayIdSeparator.setVisible(true);
        } else {
            displayIdStatusLabel.setText("");
            displayIdStatusLabel.setVisible(false);
            displayIdSeparator.setVisible(false);
        }
        if (displayIdStatusLabel.getParent() != null) {
            displayIdStatusLabel.getParent().revalidate();
            displayIdStatusLabel.getParent().repaint();
        }
    }

    private void restoreWindowSize() {
        Preferences p = Preferences.userNodeForPackage(MainFrame.class);
        int w = Math.max(p.getInt("win.w", 920), 920);
        int h = Math.max(p.getInt("win.h", 320), 320);
        frame.setSize(w, h);
    }

    private void persistWindowSize() {
        Preferences p = Preferences.userNodeForPackage(MainFrame.class);
        p.putInt("win.w", frame.getWidth());
        p.putInt("win.h", frame.getHeight());
    }

    private void startServices() {
        new ConsoleRedirect().redirect(logArea);
        new ClientServiceRunner().start();
    }

    public void hideFrame() {
        frame.setVisible(false);
    }

    public void showFrame() {
        frame.setVisible(true);
    }

    public void showTrayMessage(String title, String message, TrayIcon.MessageType type) {
        if (trayManager != null) {
            trayManager.showMessage(title, message, type);
        }
    }

    private Image loadLogo() {
        URL iconUrl = MyGuiApp.class.getResource("/zafta_logo.png");

        if (iconUrl == null) {
            System.err.println("Window icon not found: zafta_logo.png");
            return null;
        }

        return new ImageIcon(iconUrl).getImage();

    }


    private static ImageIcon loadIcon(String fileName, int w, int h) {
        URL location = MyGuiApp.class.getResource("/" + fileName);
        if (location == null) {
            System.err.println("Icon not found: /" + fileName);
            return null;
        }

        ImageIcon icon = new ImageIcon(location);
        Image img = icon.getImage().getScaledInstance(w, h, Image.SCALE_SMOOTH);
        return new ImageIcon(img);
    }


    private JPanel createLogPanel() {
        logScroll = new JScrollPane(logArea);
        JPanel panel = new JPanel(new BorderLayout());
        panel.add(logScroll, BorderLayout.CENTER);

        return panel;
    }

    private void toggleLogVisibility() {
        logScroll.setVisible(showLogCheck.isSelected());
        frame.revalidate();
        frame.repaint();
    }


    private void updateSettingsPasswordButtonLabel() {
        if (settingsPasswordBtn == null) {
            return;
        }
        if (settingsPasswordService.isPasswordConfigured()) {
            settingsPasswordBtn.setText("تغییر رمز تنظیمات");
            settingsPasswordBtn.setToolTipText("تغییر رمز عبور دسترسی به تنظیمات");
        } else {
            settingsPasswordBtn.setText("تعیین رمز تنظیمات");
            settingsPasswordBtn.setToolTipText("تعیین رمز عبور برای حفاظت از تنظیمات");
        }
    }

    private String resolveInitialCounterId() {
        return credentialVaultService.loadCredentials()
                .map(AgentCredentialVaultService.LoadedCredentials::counterId)
                .filter(id -> id != null && !id.isBlank())
                .orElse("1");
    }

    private String resolveContextIdentifier() {
        return credentialVaultService.loadCredentials()
                .map(creds -> creds.clientId() != null && !creds.clientId().isBlank()
                        ? creds.clientId()
                        : creds.counterId())
                .orElse(null);
    }

    private void showRecoveryKeyIfPresent(char[] recoveryKey, String introMessage) {
        if (recoveryKey == null || recoveryKey.length == 0) {
            return;
        }
        try {
            RecoveryKeyDialog keyDialog = new RecoveryKeyDialog(frame, recoveryKey, introMessage);
            keyDialog.setVisible(true);
        } finally {
            Arrays.fill(recoveryKey, '\0');
        }
    }
}