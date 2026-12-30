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
    private PopupMenu trayPopupMenu;
    private MenuItem offlineItem;
    private MenuItem exitItem;
    private final JFrame frame;
    private Runnable offlineTurnAction;
    private boolean offlineTurnVisible = false;
    private boolean offlineTurnEnabled = false;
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
            trayPopupMenu = new PopupMenu();

            MenuItem openItem = new MenuItem("Show");
            offlineItem = new MenuItem("Offline Turn (TK)");
            exitItem = new MenuItem("Exit");

            openItem.addActionListener(e -> restoreFrame());
            offlineItem.addActionListener(e -> {
                if (offlineTurnAction != null) {
                    SwingUtilities.invokeLater(offlineTurnAction);
                }
            });
            exitItem.addActionListener(e -> exitApplication());

            offlineItem.setEnabled(offlineTurnEnabled);
            trayPopupMenu.add(openItem);
            if (offlineTurnVisible) {
                trayPopupMenu.add(offlineItem);
            }
            trayPopupMenu.add(exitItem);

            Image image = ImageIO.read(
                    Objects.requireNonNull(getClass().getResource("/zafta_logo.png"))
            );

            trayIcon = new TrayIcon(image, "Zafta QMS System", trayPopupMenu);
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

    public void setOfflineTurnAvailability(boolean visible, boolean enabled) {
        this.offlineTurnVisible = visible;
        this.offlineTurnEnabled = visible && enabled;
        if (offlineItem == null || trayPopupMenu == null) {
            return;
        }
        offlineItem.setEnabled(this.offlineTurnEnabled);
        boolean present = false;
        for (int i = 0; i < trayPopupMenu.getItemCount(); i++) {
            if (trayPopupMenu.getItem(i) == offlineItem) {
                present = true;
                break;
            }
        }
        if (visible && !present) {
            int insertIdx = Math.max(0, trayPopupMenu.getItemCount() - 1);
            trayPopupMenu.insert(offlineItem, insertIdx);
        } else if (!visible && present) {
            trayPopupMenu.remove(offlineItem);
        }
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
