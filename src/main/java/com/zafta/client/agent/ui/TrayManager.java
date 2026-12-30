package com.zafta.client.agent.ui;

import com.zafta.client.agent.system.SingleInstanceLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.util.Objects;

public class TrayManager {

    private static final Logger LOGGER = LoggerFactory.getLogger(TrayManager.class);

    private TrayIcon trayIcon;
    private final JFrame frame;
    private Runnable offlineTurnAction;
    private AppNotifier.AuthStatus lastAuthStatus = AppNotifier.AuthStatus.UNINITIALIZED;
    private AppNotifier.ConnectionStatus lastConnectionStatus = AppNotifier.ConnectionStatus.UNINITIALIZED;

    public TrayManager(JFrame frame) {
        this.frame = frame;
    }

    public void setOfflineTurnAction(Runnable offlineTurnAction) {
        this.offlineTurnAction = offlineTurnAction;
    }

    public void install() {
        if (!SystemTray.isSupported()) {
            LOGGER.warn("System tray not supported");
            return;
        }

        try {
            SystemTray tray = SystemTray.getSystemTray();
            PopupMenu menu = new PopupMenu();

            MenuItem openItem = new MenuItem("Show");
            MenuItem offlineItem = new MenuItem("Offline Turn (TK)");
            MenuItem exitItem = new MenuItem("Exit");

            openItem.addActionListener(e -> restoreFrame());
            offlineItem.addActionListener(e -> {
                if (offlineTurnAction != null) {
                    SwingUtilities.invokeLater(offlineTurnAction);
                }
            });
            exitItem.addActionListener(e -> exitApplication());

            menu.add(openItem);
            menu.add(offlineItem);
            menu.add(exitItem);

            Image image = ImageIO.read(
                    Objects.requireNonNull(getClass().getResource("/zafta_logo.png"))
            );

            trayIcon = new TrayIcon(image, "Zafta QMS System", menu);
            trayIcon.setImageAutoSize(true);
            trayIcon.setToolTip("سامانه فراخوان باجه شرکت زفتا");

            trayIcon.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    if (e.getClickCount() == 2) {
                        restoreFrame();
                    }
                }
            });

            tray.add(trayIcon);

        } catch (AWTException | IOException e) {
            LOGGER.error("Tray install failed", e);
        }
    }

    public void showMessage(String title, String message, TrayIcon.MessageType type) {
        if (trayIcon != null) {
            trayIcon.displayMessage(title, message, type);
        }
    }

    public void updateAuthStatus(AppNotifier.AuthStatus status) {
        if (status == null) {
            return;
        }
        this.lastAuthStatus = status;
        refreshToolTip();
    }

    public void updateConnectionStatus(AppNotifier.ConnectionStatus status) {
        if (status == null) {
            return;
        }
        this.lastConnectionStatus = status;
        refreshToolTip();
    }

    private void refreshToolTip() {
        if (trayIcon == null) {
            return;
        }
        String connText = switch (lastConnectionStatus) {
            case CONNECTED -> "متصل به سرور";
            case DISCONNECTED -> "قطع ارتباط با سرور";
            case UNINITIALIZED -> "در حال بررسی اتصال";
        };
        String authText = switch (lastAuthStatus) {
            case MISSING_CREDENTIALS -> "اعتبارنامه تنظیم نشده";
            case AUTH_REJECTED -> "خطای احراز هویت باجه";
            case NETWORK_ERROR -> "خطای ارتباط با سرور";
            case UNVERIFIED -> "عدم امکان بررسی توکن";
            case AUTHENTICATED -> "احراز هویت برقرار";
            case UNINITIALIZED -> "در حال راه‌اندازی";
        };
        trayIcon.setToolTip("سامانه فراخوان باجه شرکت زفتا — " + connText + " | " + authText);
    }

    private void restoreFrame() {
        SwingUtilities.invokeLater(() -> {
            frame.setExtendedState(Frame.NORMAL);
            frame.setVisible(true);
            frame.toFront();
        });
    }

    private void exitApplication() {
        showMessage(
                "سامانه نوبت دهی شرکت زفتا",
                "سرویس نرم افزار باجه متوقف شد",
                TrayIcon.MessageType.INFO
        );

        SingleInstanceLock.release();
        System.exit(0);
    }
}
