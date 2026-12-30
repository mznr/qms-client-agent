package com.zafta.client.agent.ui;

import com.zafta.client.agent.models.counter.DisplayType;

import javax.swing.*;
import java.awt.TrayIcon;
import java.util.Objects;
import java.util.function.Consumer;

public final class AppNotifier {

    private static volatile Consumer<Notification> handler;
    private static volatile Consumer<AuthStatus> authStatusListener;
    private static volatile Consumer<ConnectionStatus> connectionStatusListener;
    private static volatile Consumer<CounterDisplayInfo> counterDisplayInfoListener;
    private static volatile Consumer<Boolean> branchOnlineEnabledListener;
    private static volatile AuthStatus currentAuthStatus = AuthStatus.UNINITIALIZED;
    private static volatile ConnectionStatus currentConnectionStatus = ConnectionStatus.UNINITIALIZED;
    private static volatile CounterDisplayInfo currentCounterDisplayInfo = null;
    private static volatile boolean currentBranchOnlineEnabled = false;

    private AppNotifier() {}

    public static void register(Consumer<Notification> h) {
        handler = h;
    }

    public static void registerAuthStatusListener(Consumer<AuthStatus> listener) {
        authStatusListener = listener;
        AuthStatus snapshot = currentAuthStatus;
        if (listener != null && snapshot != AuthStatus.UNINITIALIZED) {
            SwingUtilities.invokeLater(() -> listener.accept(snapshot));
        }
    }

    public static void registerConnectionStatusListener(Consumer<ConnectionStatus> listener) {
        connectionStatusListener = listener;
        ConnectionStatus snapshot = currentConnectionStatus;
        if (listener != null && snapshot != ConnectionStatus.UNINITIALIZED) {
            SwingUtilities.invokeLater(() -> listener.accept(snapshot));
        }
    }

    public static void registerCounterDisplayInfoListener(Consumer<CounterDisplayInfo> listener) {
        counterDisplayInfoListener = listener;
        CounterDisplayInfo snapshot = currentCounterDisplayInfo;
        if (listener != null) {
            SwingUtilities.invokeLater(() -> listener.accept(snapshot));
        }
    }

    public static void updateCounterDisplayInfo(DisplayType displayType, Integer displayId) {
        CounterDisplayInfo next = new CounterDisplayInfo(displayType, displayId);
        if (Objects.equals(currentCounterDisplayInfo, next)) {
            return;
        }
        currentCounterDisplayInfo = next;
        Consumer<CounterDisplayInfo> listener = counterDisplayInfoListener;
        if (listener != null) {
            SwingUtilities.invokeLater(() -> listener.accept(next));
        }
    }

    public static void clearCounterDisplayInfo() {
        if (currentCounterDisplayInfo == null) {
            return;
        }
        currentCounterDisplayInfo = null;
        Consumer<CounterDisplayInfo> listener = counterDisplayInfoListener;
        if (listener != null) {
            SwingUtilities.invokeLater(() -> listener.accept(null));
        }
    }

    public static void registerBranchOnlineEnabledListener(Consumer<Boolean> listener) {
        branchOnlineEnabledListener = listener;
        boolean snapshot = currentBranchOnlineEnabled;
        if (listener != null) {
            SwingUtilities.invokeLater(() -> listener.accept(snapshot));
        }
    }

    public static void updateBranchOnlineEnabled(boolean enabled) {
        if (currentBranchOnlineEnabled == enabled) {
            return;
        }
        currentBranchOnlineEnabled = enabled;
        Consumer<Boolean> listener = branchOnlineEnabledListener;
        if (listener != null) {
            SwingUtilities.invokeLater(() -> listener.accept(enabled));
        }
    }

    public static boolean isBranchOnlineEnabled() {
        return currentBranchOnlineEnabled;
    }

    public static void updateAuthStatus(AuthStatus status) {
        if (status == null) {
            return;
        }
        currentAuthStatus = status;
        Consumer<AuthStatus> listener = authStatusListener;
        if (listener != null) {
            SwingUtilities.invokeLater(() -> listener.accept(status));
        }
    }

    public static void updateConnectionStatus(ConnectionStatus status) {
        if (status == null) {
            return;
        }
        currentConnectionStatus = status;
        Consumer<ConnectionStatus> listener = connectionStatusListener;
        if (listener != null) {
            SwingUtilities.invokeLater(() -> listener.accept(status));
        }
    }

    public static AuthStatus getCurrentAuthStatus() {
        return currentAuthStatus;
    }

    public static ConnectionStatus getCurrentConnectionStatus() {
        return currentConnectionStatus;
    }

    public static void notify(String title, String message, TrayIcon.MessageType type) {
        Consumer<Notification> currentHandler = handler;
        if (currentHandler != null) {
            SwingUtilities.invokeLater(() ->
                    currentHandler.accept(new Notification(title, message, type))
            );
        }
    }
    /*public static void notify(String title, String message, TrayIcon.MessageType type) {
        if (handler != null) {
            handler.accept(new Notification(title, message, type));
        }
    }*/

    public enum AuthStatus {
        UNINITIALIZED,
        MISSING_CREDENTIALS,
        AUTH_REJECTED,
        NETWORK_ERROR,
        UNVERIFIED,
        AUTHENTICATED
    }

    public enum ConnectionStatus {
        UNINITIALIZED,
        CONNECTED,
        DISCONNECTED
    }

    public record Notification(String title, String message, TrayIcon.MessageType type) {}

    public record CounterDisplayInfo(DisplayType displayType, Integer displayId) {}
}
