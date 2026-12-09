package com.zafta.client.agent.ui;

import javax.swing.*;
import java.awt.TrayIcon;
import java.util.function.Consumer;

public final class AppNotifier {

    private static volatile Consumer<Notification> handler;
    private static volatile Consumer<AuthStatus> authStatusListener;
    private static volatile Consumer<ConnectionStatus> connectionStatusListener;
    private static volatile AuthStatus currentAuthStatus = AuthStatus.UNINITIALIZED;
    private static volatile ConnectionStatus currentConnectionStatus = ConnectionStatus.UNINITIALIZED;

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
}
