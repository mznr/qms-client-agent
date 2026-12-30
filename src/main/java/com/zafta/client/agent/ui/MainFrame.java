package com.zafta.client.agent.ui;

import com.zafta.client.agent.ClientAgentApplication;
import com.zafta.client.agent.MyGuiApp;
import com.zafta.client.agent.config.AgentCredentialVaultService;
import com.zafta.client.agent.config.AgentRuntimeSettingsService;
import com.zafta.client.agent.config.SettingsPasswordVaultService;
import com.zafta.client.agent.models.counter.DisplayType;
import com.zafta.client.agent.services.AgentTokenService;
import com.zafta.client.agent.services.ClientServiceRunner;
import com.zafta.client.agent.services.QMSAgentService;
import com.zafta.client.agent.system.AppMetadata;
import com.zafta.client.agent.system.ConsoleRedirect;
import com.zafta.client.agent.system.SingleInstanceLock;
import com.zafta.client.agent.ui.dialogs.AgentSettingsOutcome;
import com.zafta.client.agent.ui.dialogs.ConfigDialog;
import com.zafta.client.agent.ui.dialogs.DialogUtils;
import com.zafta.client.agent.ui.dialogs.HelpDialog;
import com.zafta.client.agent.ui.dialogs.OfflineTurnClaimDialog;
import com.zafta.client.agent.ui.dialogs.RecoveryKeyDialog;
import com.zafta.client.agent.ui.dialogs.SettingsPasswordDialog;
import com.zafta.client.agent.ui.dialogs.SettingsUnlockDialog;
import com.zafta.client.agent.ui.theme.AppTheme;
import com.zafta.client.agent.ui.theme.VectorIcons;
import org.springframework.context.ConfigurableApplicationContext;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.net.URL;
import java.util.Arrays;
import java.util.prefs.Preferences;

public class MainFrame {

    private final JFrame frame = new JFrame("نرم‌افزار فراخوان باجه");
    private final JTextArea logArea = new JTextArea();
    private TrayManager trayManager;

    private JCheckBox showLogCheck;
    private JScrollPane logScroll;
    private JPanel consoleCard;
    private JPanel consoleHeader;
    private JLabel consoleTitleLabel;
    private JPanel statusBarPanel;
    private JPanel restartBannerPanel;
    private JLabel restartBannerLabel;
    private JButton restartNowBtn;
    private JPanel actionBarPanel;

    private JPanel authPill;
    private JLabel authStatusLabel;
    private JPanel connectionPill;
    private JLabel connectionStatusLabel;
    private JLabel counterBadgeLabel;
    private JLabel displayIdBadgeLabel;
    private JButton themeToggleBtn;
    private JButton configBtn;
    private JButton offlineTurnBtn;
    private JButton settingsPasswordBtn;
    private JButton helpBtn;
    private JButton exitBtn;
    private JButton clearLogBtn;

    private AppNotifier.AuthStatus lastAuthStatus = AppNotifier.AuthStatus.UNINITIALIZED;
    private AppNotifier.ConnectionStatus lastConnStatus = AppNotifier.ConnectionStatus.UNINITIALIZED;
    private volatile boolean branchOnlineEnabled = false;
    private volatile boolean restartPending = false;

    private final SettingsPasswordVaultService settingsPasswordService = new SettingsPasswordVaultService();
    private final AgentCredentialVaultService credentialVaultService = new AgentCredentialVaultService();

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
        frame.setIconImage(loadLogo());

        JPanel root = new JPanel(new BorderLayout(0, 10));
        root.setBorder(BorderFactory.createEmptyBorder(0, 0, 10, 0));
        root.setBackground(AppTheme.bg());

        // Top section: Branded Gradient Header + Status Pill Strip
        JPanel topStack = new JPanel();
        topStack.setLayout(new BoxLayout(topStack, BoxLayout.Y_AXIS));
        topStack.setOpaque(false);
        topStack.add(createHeaderPanel());
        topStack.add(createStatusStrip());
        topStack.add(createRestartBanner());
        root.add(topStack, BorderLayout.NORTH);

        // Center: Sleek Modern Console Card
        JPanel centerWrap = new JPanel(new BorderLayout());
        centerWrap.setOpaque(false);
        centerWrap.setBorder(BorderFactory.createEmptyBorder(0, 12, 0, 12));
        centerWrap.add(createLogPanel(), BorderLayout.CENTER);
        root.add(centerWrap, BorderLayout.CENTER);

        // Bottom: Grouped Action Toolbar
        JPanel bottomWrap = new JPanel(new BorderLayout());
        bottomWrap.setOpaque(false);
        bottomWrap.setBorder(BorderFactory.createEmptyBorder(0, 12, 0, 12));
        bottomWrap.add(createActionToolbar(), BorderLayout.CENTER);
        root.add(bottomWrap, BorderLayout.SOUTH);

        frame.setContentPane(root);

        applyDynamicColors();
        updateAuthStatusUI(AppNotifier.AuthStatus.UNINITIALIZED);
        updateConnectionStatusUI(AppNotifier.ConnectionStatus.UNINITIALIZED);

        int targetWidth = Math.max(920, actionBarPanel.getPreferredSize().width + 48);
        Rectangle usable = getUsableScreenBounds();
        int clampedWidth = Math.min(targetWidth, Math.max(760, usable.width - 40));
        int clampedHeight = Math.min(360, Math.max(320, usable.height - 40));
        frame.setMinimumSize(new Dimension(Math.min(760, clampedWidth), 320));
        frame.setSize(clampedWidth, clampedHeight);
        frame.setExtendedState(Frame.NORMAL);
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

    private JPanel createHeaderPanel() {
        JPanel header = new JPanel(new BorderLayout(12, 0)) {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                GradientPaint gp = new GradientPaint(
                        0, 0, AppTheme.heroStart(),
                        getWidth(), getHeight(), AppTheme.heroEnd()
                );
                g2.setPaint(gp);
                g2.fillRect(0, 0, getWidth(), getHeight());
                g2.setColor(AppTheme.isDark() ? AppTheme.border() : new Color(255, 255, 255, 35));
                g2.drawLine(0, getHeight() - 1, getWidth(), getHeight() - 1);
                g2.dispose();
            }
        };
        header.setOpaque(false);
        header.setBorder(BorderFactory.createEmptyBorder(10, 14, 10, 14));

        // Right side (RTL): Logo + Title + Counter/Display Badges
        JPanel brandSide = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        brandSide.setOpaque(false);

        displayIdBadgeLabel = createHeaderBadge("");
        displayIdBadgeLabel.setToolTipText("شناسه داخلی نمایشگر ماتریسی HID باجه");
        displayIdBadgeLabel.setVisible(false);
        brandSide.add(displayIdBadgeLabel);

        counterBadgeLabel = createHeaderBadge("باجه " + resolveInitialCounterId());
        counterBadgeLabel.setToolTipText("شناسه باجه فعال");
        brandSide.add(counterBadgeLabel);

        JLabel title = new JLabel("نرم‌افزار فراخوان باجه");
        title.setFont(AppFonts.PERSIAN_BOLD.deriveFont(15.5f));
        title.setForeground(Color.WHITE);
        brandSide.add(title);

        Image logo = loadLogo();
        if (logo != null) {
            JLabel logoLabel = new JLabel(new ImageIcon(logo.getScaledInstance(28, 28, Image.SCALE_SMOOTH)));
            brandSide.add(logoLabel);
        }

        // Left side (RTL): Version + Theme Toggle
        JPanel utilSide = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        utilSide.setOpaque(false);

        themeToggleBtn = new JButton();
        themeToggleBtn.setFocusable(false);
        themeToggleBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        themeToggleBtn.setOpaque(false);
        themeToggleBtn.setContentAreaFilled(false);
        themeToggleBtn.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(255, 255, 255, 80), 1, true),
                BorderFactory.createEmptyBorder(5, 8, 5, 8)
        ));
        themeToggleBtn.addActionListener(e -> {
            boolean nextDark = !AppTheme.isDark();
            UIInitializer.switchTheme(nextDark);
            applyDynamicColors();
            updateAuthStatusUI(lastAuthStatus);
            updateConnectionStatusUI(lastConnStatus);
            frame.revalidate();
            frame.repaint();
        });
        utilSide.add(themeToggleBtn);

        JLabel versionLabel = new JLabel("v" + AppMetadata.getAppVersion());
        versionLabel.setFont(AppFonts.MONO.deriveFont(Font.BOLD, 11.5f));
        versionLabel.setForeground(new Color(255, 255, 255, 200));
        versionLabel.setBorder(BorderFactory.createEmptyBorder(0, 4, 0, 4));
        utilSide.add(versionLabel);

        header.add(utilSide, BorderLayout.WEST);
        header.add(brandSide, BorderLayout.EAST);
        return header;
    }

    private JLabel createHeaderBadge(String text) {
        JLabel badge = new JLabel(text) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(new Color(255, 255, 255, 38));
                g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 6, 6);
                g2.setColor(new Color(255, 255, 255, 70));
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 6, 6);
                g2.dispose();
                super.paintComponent(g);
            }
        };
        badge.setOpaque(false);
        badge.setFont(AppFonts.PERSIAN_BOLD.deriveFont(12f));
        badge.setForeground(Color.WHITE);
        badge.setBorder(BorderFactory.createEmptyBorder(3, 12, 3, 12));
        return badge;
    }

    private JPanel createStatusStrip() {
        statusBarPanel = new JPanel(new FlowLayout(FlowLayout.CENTER, 12, 8));
        statusBarPanel.setOpaque(true);

        authStatusLabel = new JLabel("در حال بررسی احراز هویت", SwingConstants.RIGHT);
        authStatusLabel.setFont(AppFonts.PERSIAN_BOLD.deriveFont(12f));
        authStatusLabel.setToolTipText("وضعیت اتصال و اعتبارنامه کلاینت باجه");
        authPill = createRoundedPill(authStatusLabel);

        connectionStatusLabel = new JLabel("در حال بررسی اتصال سرور", SwingConstants.RIGHT);
        connectionStatusLabel.setFont(AppFonts.PERSIAN_BOLD.deriveFont(12f));
        connectionStatusLabel.setToolTipText("وضعیت اتصال به سرور سامانه نوبت‌دهی");
        connectionPill = createRoundedPill(connectionStatusLabel);

        statusBarPanel.add(authPill);
        statusBarPanel.add(connectionPill);
        return statusBarPanel;
    }

    private JPanel createRestartBanner() {
        restartBannerPanel = new JPanel(new BorderLayout(10, 0));
        restartBannerPanel.setOpaque(true);
        restartBannerPanel.setVisible(restartPending);

        restartBannerLabel = new JLabel(
                "تغییرات ذخیره شده برای اعمال کامل نیازمند راه‌اندازی مجدد برنامه هستند.",
                SwingConstants.RIGHT
        );
        restartBannerLabel.setFont(AppFonts.PERSIAN_BOLD.deriveFont(12f));

        restartNowBtn = new JButton("بستن برنامه برای راه‌اندازی مجدد");
        restartNowBtn.setFont(AppFonts.PERSIAN_BOLD.deriveFont(11.5f));
        restartNowBtn.setFocusPainted(false);
        restartNowBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        restartNowBtn.addActionListener(e -> shutdownForRestart());

        JPanel leftWrap = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        leftWrap.setOpaque(false);
        leftWrap.add(restartNowBtn);

        restartBannerPanel.add(leftWrap, BorderLayout.WEST);
        restartBannerPanel.add(restartBannerLabel, BorderLayout.CENTER);
        return restartBannerPanel;
    }

    private void setRestartPending(boolean pending) {
        this.restartPending = pending;
        if (restartBannerPanel != null) {
            restartBannerPanel.setVisible(pending);
            restartBannerPanel.revalidate();
            restartBannerPanel.repaint();
        }
        frame.revalidate();
        frame.repaint();
    }

    private void shutdownForRestart() {
        try {
            ConfigurableApplicationContext ctx = ClientAgentApplication.getContext();
            if (ctx != null && ctx.isActive()) {
                ctx.close();
            }
        } catch (Exception ignored) {
            // Proceed with clean GUI shutdown
        }
        SingleInstanceLock.release();
        frame.dispose();
        System.exit(0);
    }

    private JPanel createRoundedPill(JLabel content) {
        JPanel pill = new JPanel(new FlowLayout(FlowLayout.CENTER, 6, 4)) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                Color bg = (Color) getClientProperty("pill.bg");
                Color border = (Color) getClientProperty("pill.border");
                if (bg != null) {
                    g2.setColor(bg);
                    g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 6, 6);
                }
                if (border != null) {
                    g2.setColor(border);
                    g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 6, 6);
                }
                g2.dispose();
                super.paintComponent(g);
            }
        };
        pill.setOpaque(false);
        pill.setBorder(BorderFactory.createEmptyBorder(1, 10, 1, 10));
        pill.add(content);
        return pill;
    }

    private JPanel createLogPanel() {
        consoleCard = new JPanel(new BorderLayout());
        consoleCard.setOpaque(true);

        consoleHeader = new JPanel(new BorderLayout(8, 0));
        consoleHeader.setBorder(BorderFactory.createEmptyBorder(6, 10, 6, 10));

        consoleTitleLabel = new JLabel("کنسول لاگ سامانه");
        consoleTitleLabel.setFont(AppFonts.PERSIAN_BOLD.deriveFont(12f));
        consoleTitleLabel.setIconTextGap(6);

        JPanel consoleControls = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        consoleControls.setOpaque(false);

        showLogCheck = new JCheckBox("نمایش لاگ", true);
        showLogCheck.setOpaque(false);
        showLogCheck.setFont(AppFonts.PERSIAN.deriveFont(12f));
        showLogCheck.addActionListener(e -> toggleLogVisibility());

        clearLogBtn = new JButton("پاک‌سازی لاگ");
        clearLogBtn.setFont(AppFonts.PERSIAN.deriveFont(11.5f));
        clearLogBtn.setToolTipText("پاک کردن محتوای کنسول لاگ");
        clearLogBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        clearLogBtn.addActionListener(e -> logArea.setText(""));

        consoleControls.add(clearLogBtn);
        consoleControls.add(showLogCheck);

        consoleHeader.add(consoleControls, BorderLayout.WEST);
        consoleHeader.add(consoleTitleLabel, BorderLayout.EAST);

        logArea.setEditable(false);
        logArea.setFont(AppFonts.MONO);
        logArea.setLineWrap(true);
        logArea.setWrapStyleWord(true);
        logArea.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));

        logScroll = new JScrollPane(logArea);
        logScroll.setBorder(BorderFactory.createEmptyBorder());

        consoleCard.add(consoleHeader, BorderLayout.NORTH);
        consoleCard.add(logScroll, BorderLayout.CENTER);
        return consoleCard;
    }

    private JPanel createActionToolbar() {
        actionBarPanel = new JPanel(new BorderLayout(10, 0));
        actionBarPanel.setOpaque(true);
        actionBarPanel.setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 12));

        configBtn = new JButton("تنظیمات");
        configBtn.setFont(AppFonts.PERSIAN_BOLD.deriveFont(12.5f));
        configBtn.setToolTipText("تنظیمات اتصال و اعتبارنامه باجه (Alt+S)");
        configBtn.setMnemonic(KeyEvent.VK_S);
        configBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        configBtn.putClientProperty("JButton.buttonType", "roundRect");

        settingsPasswordBtn = new JButton();
        settingsPasswordBtn.setFont(AppFonts.PERSIAN.deriveFont(12.5f));
        settingsPasswordBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        updateSettingsPasswordButtonLabel();

        helpBtn = new JButton("راهنمای کلیدها");
        helpBtn.setFont(AppFonts.PERSIAN.deriveFont(12.5f));
        helpBtn.setToolTipText("راهنمای کلیدهای میانبر (F1 / Alt+H)");
        helpBtn.setMnemonic(KeyEvent.VK_H);
        helpBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

        offlineTurnBtn = new JButton("نوبت آفلاین (TK)");
        offlineTurnBtn.setFont(AppFonts.PERSIAN.deriveFont(12.5f));
        offlineTurnBtn.setToolTipText("جستجو و ثبت خدمت نوبت اینترنتی با کد پیگیری TK یا کد ملی (Alt+O)");
        offlineTurnBtn.setMnemonic(KeyEvent.VK_O);
        offlineTurnBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        offlineTurnBtn.setVisible(false);
        offlineTurnBtn.setEnabled(false);

        exitBtn = new JButton("خروج از برنامه");
        exitBtn.setFont(AppFonts.PERSIAN_BOLD.deriveFont(12.5f));
        exitBtn.setToolTipText("خروج کامل از برنامه (Alt+X)");
        exitBtn.setMnemonic(KeyEvent.VK_X);
        exitBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

        bindActionListeners();

        JPanel rightGroup = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        rightGroup.setOpaque(false);
        rightGroup.add(helpBtn);
        rightGroup.add(offlineTurnBtn);
        rightGroup.add(settingsPasswordBtn);
        rightGroup.add(configBtn);

        JPanel leftGroup = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        leftGroup.setOpaque(false);
        leftGroup.add(exitBtn);

        actionBarPanel.add(leftGroup, BorderLayout.WEST);
        actionBarPanel.add(rightGroup, BorderLayout.EAST);
        return actionBarPanel;
    }

    private void bindActionListeners() {
        helpBtn.addActionListener(e -> {
            configBtn.setEnabled(false);
            helpBtn.setEnabled(false);
            if (offlineTurnBtn != null) offlineTurnBtn.setEnabled(false);
            try {
                new HelpDialog(frame).setVisible(true);
            } finally {
                configBtn.setEnabled(true);
                helpBtn.setEnabled(true);
                refreshOfflineTurnAvailability();
            }
        });

        offlineTurnBtn.addActionListener(e -> openOfflineTurnDialog());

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
            if (offlineTurnBtn != null) offlineTurnBtn.setEnabled(false);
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
                refreshOfflineTurnAvailability();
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
            if (offlineTurnBtn != null) offlineTurnBtn.setEnabled(false);

            new ConfigDialog(
                    frame,
                    credentialVaultService,
                    this.restartPending,
                    updated -> {
                        boolean liveReloadApplied = false;
                        if (!updated.isCounterIdChanged()) {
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
                                    if (updated.isServerUrlChanged() || updated.isCredentialsUpdated()) {
                                        ctx.getBean(AgentTokenService.class).reloadConfiguration(
                                                updated.isServerUrlChanged() ? updated.getServerUrl() : null,
                                                updated.getClientId(),
                                                updated.getClientSecret()
                                        );
                                    }
                                    ctx.getBean(QMSAgentService.class).reloadRuntimeConfiguration(
                                            newCounterId,
                                            updated.isServerUrlChanged()
                                    );
                                    liveReloadApplied = true;
                                }
                            } catch (Exception ignored) {
                                // Credentials/settings are already persisted in DPAPI vault for next boot.
                            } finally {
                                updated.setClientSecret(null);
                            }
                        } else {
                            updated.setClientSecret(null);
                        }

                        AgentSettingsOutcome outcome = AgentSettingsOutcome.evaluate(
                                updated.isCounterIdChanged(),
                                updated.isServerUrlChanged(),
                                updated.isCredentialsUpdated(),
                                liveReloadApplied,
                                this.restartPending
                        );

                        switch (outcome) {
                            case RESTART_REQUIRED -> {
                                setRestartPending(true);
                                if (updated.getCounterId() != null && !updated.getCounterId().isBlank() && counterBadgeLabel != null) {
                                    counterBadgeLabel.setText("باجه " + updated.getCounterId().trim() + " (در انتظار ری‌استارت)");
                                }
                                AppNotifier.notify(
                                        "نیاز به راه‌اندازی مجدد",
                                        "تغییرات ذخیره شد؛ برای اعمال کامل برنامه را مجدداً اجرا نمایید.",
                                        TrayIcon.MessageType.WARNING
                                );
                                int choice = DialogUtils.showConfirmOptions(
                                        frame,
                                        "نیاز به راه‌اندازی مجدد",
                                        "تغییرات با موفقیت ذخیره شد.\n"
                                                + "برای اعمال کامل این تغییرات (از جمله تغییر شناسه باجه یا راه‌اندازی سرویس)، برنامه باید بسته شده و مجدداً اجرا شود.\n"
                                                + "آیا اکنون برنامه بسته شود؟",
                                        JOptionPane.WARNING_MESSAGE,
                                        "بستن برنامه اکنون",
                                        "بعداً انجام می‌دهم"
                                );
                                if (choice == 0) {
                                    shutdownForRestart();
                                }
                            }
                            case LIVE_RELOAD_APPLIED -> {
                                if (updated.getCounterId() != null && !updated.getCounterId().isBlank() && counterBadgeLabel != null) {
                                    counterBadgeLabel.setText("باجه " + updated.getCounterId().trim());
                                }
                                AppNotifier.notify(
                                        "ذخیره",
                                        "تنظیمات و اعتبارنامه با امنیت DPAPI ذخیره و به صورت زنده اعمال شد",
                                        TrayIcon.MessageType.INFO
                                );
                                DialogUtils.info(
                                        frame,
                                        "تنظیمات با موفقیت ذخیره و بدون نیاز به راه‌اندازی مجدد به صورت زنده اعمال شد."
                                );
                            }
                            case NO_CHANGES -> DialogUtils.info(
                                    frame,
                                    "تغییری در تنظیمات ایجاد نشد."
                            );
                        }
                    }
            ).setVisible(true);

            configBtn.setEnabled(true);
            settingsPasswordBtn.setEnabled(true);
            helpBtn.setEnabled(true);
            refreshOfflineTurnAvailability();
        });
    }

    private void applyDynamicColors() {
        boolean dark = AppTheme.isDark();
        frame.getContentPane().setBackground(AppTheme.bg());

        statusBarPanel.setBackground(AppTheme.surface());
        statusBarPanel.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, AppTheme.border()));

        if (restartBannerPanel != null) {
            Color warnBg = dark ? AppTheme.WARNING_DARK_BG : AppTheme.WARNING_LIGHT_BG;
            Color warnFg = dark ? AppTheme.WARNING_TEXT_DARK : new Color(0x92400E);
            restartBannerPanel.setBackground(warnBg);
            restartBannerPanel.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, 0, 1, 0, AppTheme.WARNING),
                    BorderFactory.createEmptyBorder(6, 14, 6, 14)
            ));
            restartBannerLabel.setForeground(warnFg);
            restartNowBtn.setBackground(AppTheme.WARNING);
            restartNowBtn.setForeground(AppTheme.MIDNIGHT);
        }

        consoleCard.setBackground(AppTheme.surface());
        consoleCard.setBorder(BorderFactory.createLineBorder(AppTheme.border(), 1, true));
        consoleHeader.setBackground(AppTheme.consoleHeaderBg());
        consoleHeader.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, AppTheme.border()),
                BorderFactory.createEmptyBorder(6, 10, 6, 10)
        ));
        consoleTitleLabel.setForeground(AppTheme.text());
        consoleTitleLabel.setIcon(VectorIcons.terminal(16, AppTheme.primary()));
        showLogCheck.setForeground(AppTheme.textMuted());
        clearLogBtn.setIcon(VectorIcons.trash(14, AppTheme.textMuted()));

        logArea.setBackground(AppTheme.consoleBg());
        logArea.setForeground(AppTheme.consoleFg());
        logArea.setCaretColor(AppTheme.consoleFg());

        actionBarPanel.setBackground(AppTheme.surface());
        actionBarPanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(AppTheme.border(), 1, true),
                BorderFactory.createEmptyBorder(8, 12, 8, 12)
        ));

        configBtn.setBackground(AppTheme.primary());
        configBtn.setForeground(Color.WHITE);
        configBtn.setIcon(VectorIcons.settings(16, Color.WHITE));

        if (offlineTurnBtn != null) {
            offlineTurnBtn.setIcon(VectorIcons.ticket(15, AppTheme.primary()));
        }

        settingsPasswordBtn.setIcon(VectorIcons.lock(15, AppTheme.primary()));
        helpBtn.setIcon(VectorIcons.help(15, AppTheme.textMuted()));

        exitBtn.setForeground(dark ? AppTheme.DANGER_TEXT_DARK : AppTheme.DANGER);
        exitBtn.setIcon(VectorIcons.exit(15, dark ? AppTheme.DANGER_TEXT_DARK : AppTheme.DANGER));

        themeToggleBtn.setIcon(dark ? VectorIcons.sun(16, new Color(0xFCD34D)) : VectorIcons.moon(16, Color.WHITE));
        themeToggleBtn.setToolTipText(dark ? "تغییر به حالت روشن" : "تغییر به حالت تاریک");
    }

    private void stylePill(JPanel pill, JLabel label, String text, String tooltip, Color dotColor, Color bg, Color fg, Color border) {
        label.setIcon(VectorIcons.statusDot(12, dotColor));
        label.setIconTextGap(6);
        label.setText(text);
        label.setForeground(fg);
        label.setToolTipText(tooltip);
        pill.putClientProperty("pill.bg", bg);
        pill.putClientProperty("pill.border", border);
        pill.repaint();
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
        trayManager.setOfflineTurnAction(this::openOfflineTurnDialog);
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
        AppNotifier.registerBranchOnlineEnabledListener(this::updateBranchOnlineEnabledUI);

        trayManager.showMessage(
                "سامانه نوبت دهی شرکت زفتا",
                "نرم افزار باجه در حال اجراست",
                TrayIcon.MessageType.INFO
        );
    }

    private void updateAuthStatusUI(AppNotifier.AuthStatus status) {
        if (authStatusLabel == null || authPill == null || status == null) {
            return;
        }
        lastAuthStatus = status;
        boolean dark = AppTheme.isDark();
        switch (status) {
            case MISSING_CREDENTIALS -> stylePill(
                    authPill, authStatusLabel,
                    "اعتبارنامه باجه تنظیم نشده",
                    "اعتبارنامه کلاینت باجه در تنظیمات (DPAPI) تعریف نشده است",
                    AppTheme.WARNING,
                    dark ? AppTheme.WARNING_DARK_BG : AppTheme.WARNING_LIGHT_BG,
                    dark ? AppTheme.WARNING_TEXT_DARK : new Color(0x92400E),
                    new Color(AppTheme.WARNING.getRed(), AppTheme.WARNING.getGreen(), AppTheme.WARNING.getBlue(), 120)
            );
            case AUTH_REJECTED -> stylePill(
                    authPill, authStatusLabel,
                    "خطای احراز هویت باجه",
                    "احراز هویت باجه توسط سرور رد شد (کد 401/403)",
                    AppTheme.DANGER,
                    dark ? AppTheme.DANGER_DARK_BG : AppTheme.DANGER_LIGHT_BG,
                    dark ? AppTheme.DANGER_TEXT_DARK : AppTheme.DANGER,
                    new Color(AppTheme.DANGER.getRed(), AppTheme.DANGER.getGreen(), AppTheme.DANGER.getBlue(), 120)
            );
            case NETWORK_ERROR -> stylePill(
                    authPill, authStatusLabel,
                    "خطای ارتباط با سرور احراز هویت",
                    "امکان ارتباط با سرور برای دریافت توکن باجه وجود ندارد",
                    AppTheme.DANGER,
                    dark ? AppTheme.DANGER_DARK_BG : AppTheme.DANGER_LIGHT_BG,
                    dark ? AppTheme.DANGER_TEXT_DARK : AppTheme.DANGER,
                    new Color(AppTheme.DANGER.getRed(), AppTheme.DANGER.getGreen(), AppTheme.DANGER.getBlue(), 120)
            );
            case UNVERIFIED -> stylePill(
                    authPill, authStatusLabel,
                    "عدم امکان بررسی اعتبار توکن (قطع ارتباط)",
                    "به دلیل قطع ارتباط با سرور، امکان بررسی اعتبار توکن وجود ندارد",
                    AppTheme.WARNING,
                    dark ? AppTheme.WARNING_DARK_BG : AppTheme.WARNING_LIGHT_BG,
                    dark ? AppTheme.WARNING_TEXT_DARK : new Color(0x92400E),
                    new Color(AppTheme.WARNING.getRed(), AppTheme.WARNING.getGreen(), AppTheme.WARNING.getBlue(), 120)
            );
            case AUTHENTICATED -> stylePill(
                    authPill, authStatusLabel,
                    "احراز هویت باجه برقرار",
                    "توکن احراز هویت باجه معتبر است",
                    AppTheme.SUCCESS,
                    dark ? AppTheme.SUCCESS_DARK_BG : AppTheme.SUCCESS_LIGHT_BG,
                    dark ? AppTheme.SUCCESS_TEXT_DARK : new Color(0x166534),
                    new Color(AppTheme.SUCCESS.getRed(), AppTheme.SUCCESS.getGreen(), AppTheme.SUCCESS.getBlue(), 120)
            );
            case UNINITIALIZED -> stylePill(
                    authPill, authStatusLabel,
                    "وضعیت احراز هویت باجه",
                    "در حال بررسی وضعیت احراز هویت باجه",
                    AppTheme.textMuted(),
                    AppTheme.elevated(),
                    AppTheme.textMuted(),
                    AppTheme.border()
            );
        }
        if (trayManager != null) {
            trayManager.updateAuthStatus(status);
        }
        refreshOfflineTurnAvailability();
    }

    private void updateConnectionStatusUI(AppNotifier.ConnectionStatus status) {
        if (connectionStatusLabel == null || connectionPill == null || status == null) {
            return;
        }
        lastConnStatus = status;
        boolean dark = AppTheme.isDark();
        switch (status) {
            case CONNECTED -> stylePill(
                    connectionPill, connectionStatusLabel,
                    "متصل به سرور",
                    "ارتباط با سرور سامانه نوبت‌دهی برقرار است",
                    AppTheme.SUCCESS,
                    dark ? AppTheme.SUCCESS_DARK_BG : AppTheme.SUCCESS_LIGHT_BG,
                    dark ? AppTheme.SUCCESS_TEXT_DARK : new Color(0x166534),
                    new Color(AppTheme.SUCCESS.getRed(), AppTheme.SUCCESS.getGreen(), AppTheme.SUCCESS.getBlue(), 120)
            );
            case DISCONNECTED -> stylePill(
                    connectionPill, connectionStatusLabel,
                    "قطع ارتباط با سرور",
                    "ارتباط با سرور سامانه نوبت‌دهی قطع شده است",
                    AppTheme.DANGER,
                    dark ? AppTheme.DANGER_DARK_BG : AppTheme.DANGER_LIGHT_BG,
                    dark ? AppTheme.DANGER_TEXT_DARK : AppTheme.DANGER,
                    new Color(AppTheme.DANGER.getRed(), AppTheme.DANGER.getGreen(), AppTheme.DANGER.getBlue(), 120)
            );
            case UNINITIALIZED -> stylePill(
                    connectionPill, connectionStatusLabel,
                    "در حال بررسی اتصال سرور",
                    "وضعیت اتصال به سرور سامانه نوبت‌دهی",
                    AppTheme.textMuted(),
                    AppTheme.elevated(),
                    AppTheme.textMuted(),
                    AppTheme.border()
            );
        }
        if (trayManager != null) {
            trayManager.updateConnectionStatus(status);
        }
        refreshOfflineTurnAvailability();
    }

    private void updateBranchOnlineEnabledUI(boolean enabled) {
        this.branchOnlineEnabled = enabled;
        refreshOfflineTurnAvailability();
    }

    private void refreshOfflineTurnAvailability() {
        boolean visible = this.branchOnlineEnabled;
        boolean ready = visible
                && lastConnStatus == AppNotifier.ConnectionStatus.CONNECTED
                && lastAuthStatus == AppNotifier.AuthStatus.AUTHENTICATED;
        if (offlineTurnBtn != null) {
            offlineTurnBtn.setVisible(visible);
            offlineTurnBtn.setEnabled(ready);
            if (!visible) {
                offlineTurnBtn.setToolTipText("نوبت‌دهی آنلاین در سرور شعبه غیرفعال است");
            } else if (lastConnStatus != AppNotifier.ConnectionStatus.CONNECTED) {
                offlineTurnBtn.setToolTipText("در انتظار اتصال به سرور محلی شعبه");
            } else if (lastAuthStatus != AppNotifier.AuthStatus.AUTHENTICATED) {
                offlineTurnBtn.setToolTipText("در انتظار تکمیل احراز هویت باجه با سرور شعبه");
            } else {
                offlineTurnBtn.setToolTipText("جستجو و ثبت خدمت نوبت اینترنتی با کد پیگیری TK یا کد ملی (Alt+O)");
            }
        }
        if (trayManager != null) {
            trayManager.setOfflineTurnAvailability(visible, ready);
        }
    }

    private void updateCounterDisplayInfoUI(AppNotifier.CounterDisplayInfo info) {
        if (displayIdBadgeLabel == null) {
            return;
        }
        boolean show = info != null
                && info.displayType() == DisplayType.DOT_MATRIX_HID
                && info.displayId() != null
                && info.displayId() > 0;
        if (show) {
            displayIdBadgeLabel.setText("نمایشگر " + info.displayId());
            displayIdBadgeLabel.setVisible(true);
        } else {
            displayIdBadgeLabel.setText("");
            displayIdBadgeLabel.setVisible(false);
        }
        if (displayIdBadgeLabel.getParent() != null) {
            displayIdBadgeLabel.getParent().revalidate();
            displayIdBadgeLabel.getParent().repaint();
        }
    }

    private static final int DEFAULT_WIDTH = 920;
    private static final int DEFAULT_HEIGHT = 360;

    private Rectangle getUsableScreenBounds() {
        GraphicsConfiguration gc = frame.getGraphicsConfiguration();
        Rectangle bounds = gc.getBounds();
        Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(gc);
        return new Rectangle(
                bounds.x + insets.left,
                bounds.y + insets.top,
                bounds.width - insets.left - insets.right,
                bounds.height - insets.top - insets.bottom
        );
    }

    private void restoreWindowSize() {
        Rectangle usable = getUsableScreenBounds();
        Preferences p = Preferences.userNodeForPackage(MainFrame.class);
        int w = p.getInt("win.w", DEFAULT_WIDTH);
        int h = p.getInt("win.h", DEFAULT_HEIGHT);
        if (w <= 0 || w > usable.width * 0.85) {
            w = DEFAULT_WIDTH;
        }
        if (h <= 0 || h > usable.height * 0.75) {
            h = DEFAULT_HEIGHT;
        }
        w = Math.min(Math.max(w, DEFAULT_WIDTH), Math.max(DEFAULT_WIDTH, usable.width - 40));
        h = Math.min(Math.max(h, DEFAULT_HEIGHT), Math.max(DEFAULT_HEIGHT, usable.height - 40));
        frame.setSize(w, h);
    }

    private void persistWindowSize() {
        if ((frame.getExtendedState() & Frame.MAXIMIZED_BOTH) != 0) {
            return;
        }
        Rectangle usable = getUsableScreenBounds();
        int w = frame.getWidth();
        int h = frame.getHeight();
        if (w > usable.width * 0.85 || h > usable.height * 0.75) {
            return;
        }
        Preferences p = Preferences.userNodeForPackage(MainFrame.class);
        p.putInt("win.w", w);
        p.putInt("win.h", h);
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

    private void toggleLogVisibility() {
        logScroll.setVisible(showLogCheck.isSelected());
        consoleCard.revalidate();
        consoleCard.repaint();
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

    private void openOfflineTurnDialog() {
        ConfigurableApplicationContext ctx = ClientAgentApplication.getContext();
        if (ctx == null || !ctx.isActive()) {
            DialogUtils.error(frame, "سرویس باجه هنوز در حال راه‌اندازی است؛ چند لحظه دیگر تلاش کنید.");
            return;
        }
        QMSAgentService agentService = ctx.getBean(QMSAgentService.class);
        if (offlineTurnBtn != null) {
            offlineTurnBtn.setEnabled(false);
        }
        try {
            new OfflineTurnClaimDialog(frame, agentService).setVisible(true);
        } finally {
            refreshOfflineTurnAvailability();
        }
    }
}
