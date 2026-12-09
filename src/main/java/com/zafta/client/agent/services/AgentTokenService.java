package com.zafta.client.agent.services;

import com.zafta.client.agent.config.AgentRuntimeSettingsService;
import com.zafta.client.agent.config.QmsAuthProperties;
import com.zafta.client.agent.ui.AppNotifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.awt.TrayIcon;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Manages machine authentication against QMS server (/api/v1/auth/agent/*) with thread-safe
 * single-flight token acquisition, proactive refresh, and reactive invalidation on HTTP 401.
 */
@Service
public class AgentTokenService {

    private static final Logger LOGGER = LoggerFactory.getLogger(AgentTokenService.class);

    private final QmsAuthProperties authProperties;
    private volatile String serverBaseUrl;
    private final JsonMapper jsonMapper;
    private final HttpClient httpClient;
    private final ReentrantLock tokenLock = new ReentrantLock();

    private volatile String accessToken;
    private volatile String refreshToken;
    private volatile Instant accessExpiresAt = Instant.EPOCH;
    private volatile Instant refreshExpiresAt = Instant.EPOCH;
    private volatile AppNotifier.AuthStatus authStatus = AppNotifier.AuthStatus.UNINITIALIZED;
    private volatile Instant authCooldownUntil = Instant.EPOCH;
    private AppNotifier.AuthStatus lastNotifiedFailureStatus = null;

    @Autowired
    public AgentTokenService(
            QmsAuthProperties authProperties,
            AgentRuntimeSettingsService runtimeSettingsService) {
        this(
                authProperties,
                runtimeSettingsService != null ? runtimeSettingsService.getServerUrl() : "http://localhost:6600",
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build(),
                JsonMapper.builder().build()
        );
    }

    public AgentTokenService(
            QmsAuthProperties authProperties,
            String serverBaseUrl) {
        this(
                authProperties,
                serverBaseUrl,
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build(),
                JsonMapper.builder().build()
        );
    }

    AgentTokenService(
            QmsAuthProperties authProperties,
            String serverBaseUrl,
            HttpClient httpClient,
            JsonMapper jsonMapper) {
        this.authProperties = authProperties;
        this.serverBaseUrl = normalizeBaseUrl(serverBaseUrl);
        this.httpClient = httpClient;
        this.jsonMapper = jsonMapper;
    }

    public String getValidAccessToken() {
        Instant now = Instant.now();
        long skew = Math.max(authProperties.getRefreshSkewSeconds(), 10);
        if (accessToken != null && !accessToken.isBlank() && now.isBefore(accessExpiresAt.minusSeconds(skew))) {
            return accessToken;
        }
        if (isFailureCooldownActive(now)) {
            LOGGER.debug("Skipping agent authentication attempt during {} cooldown", authStatus);
            return null;
        }

        tokenLock.lock();
        try {
            now = Instant.now();
            if (accessToken != null && !accessToken.isBlank() && now.isBefore(accessExpiresAt.minusSeconds(skew))) {
                return accessToken;
            }
            if (isFailureCooldownActive(now)) {
                LOGGER.debug("Skipping agent authentication attempt during {} cooldown", authStatus);
                return null;
            }
            if (refreshToken != null && !refreshToken.isBlank() && now.isBefore(refreshExpiresAt.minusSeconds(10))) {
                if (tryRefreshToken()) {
                    return accessToken;
                }
            }
            return authenticateFresh();
        } finally {
            tokenLock.unlock();
        }
    }

    public AppNotifier.AuthStatus getAuthStatus() {
        return authStatus;
    }

    public boolean isInAuthFailureCooldown() {
        return isFailureCooldownActive(Instant.now());
    }

    public long getDisconnectGraceSeconds() {
        return Math.max(authProperties.getDisconnectGraceSeconds(), 0L);
    }

    public int getDisconnectFailureThreshold() {
        return Math.max(authProperties.getDisconnectFailureThreshold(), 1);
    }

    public void markServerDisconnected() {
        tokenLock.lock();
        try {
            if (accessToken != null && !accessToken.isBlank()
                    && (authStatus == AppNotifier.AuthStatus.AUTHENTICATED
                    || authStatus == AppNotifier.AuthStatus.UNVERIFIED)) {
                setAuthStatus(AppNotifier.AuthStatus.UNVERIFIED);
            }
        } finally {
            tokenLock.unlock();
        }
    }

    public void markServerConnectedAndTokenActive() {
        tokenLock.lock();
        try {
            Instant now = Instant.now();
            long skew = Math.max(authProperties.getRefreshSkewSeconds(), 10);
            boolean hasValidCachedToken = accessToken != null && !accessToken.isBlank()
                    && now.isBefore(accessExpiresAt.minusSeconds(skew));
            if (hasValidCachedToken && (authStatus == AppNotifier.AuthStatus.UNVERIFIED
                    || authStatus == AppNotifier.AuthStatus.NETWORK_ERROR
                    || authStatus == AppNotifier.AuthStatus.UNINITIALIZED)) {
                this.authCooldownUntil = Instant.EPOCH;
                this.lastNotifiedFailureStatus = null;
                setAuthStatus(AppNotifier.AuthStatus.AUTHENTICATED);
            }
        } finally {
            tokenLock.unlock();
        }
    }

    public void clearNetworkErrorCooldown() {
        tokenLock.lock();
        try {
            if (authStatus == AppNotifier.AuthStatus.NETWORK_ERROR) {
                this.authCooldownUntil = Instant.EPOCH;
            }
        } finally {
            tokenLock.unlock();
        }
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setCredentialVaultService(
            com.zafta.client.agent.config.AgentCredentialVaultService vaultService) {
        if (vaultService == null) {
            return;
        }
        vaultService.loadCredentials().ifPresent(creds -> {
            tokenLock.lock();
            try {
                if (creds.clientId() != null && !creds.clientId().isBlank()) {
                    authProperties.setClientId(creds.clientId().trim());
                }
                if (creds.clientSecret() != null && !creds.clientSecret().isBlank()) {
                    authProperties.setClientSecret(creds.clientSecret().trim());
                }
            } finally {
                tokenLock.unlock();
            }
        });
    }

    public String getServerBaseUrl() {
        return serverBaseUrl;
    }

    public void reloadCredentials(String clientId, String clientSecret) {
        reloadConfiguration(null, clientId, clientSecret);
    }

    public void reloadConfiguration(String newServerUrl, String clientId, String clientSecret) {
        tokenLock.lock();
        try {
            if (newServerUrl != null && !newServerUrl.isBlank()) {
                this.serverBaseUrl = normalizeBaseUrl(newServerUrl);
            }
            if (clientId != null && !clientId.isBlank()) {
                authProperties.setClientId(clientId.trim());
            }
            if (clientSecret != null && !clientSecret.isBlank()) {
                authProperties.setClientSecret(clientSecret.trim());
            }
            this.accessToken = null;
            this.refreshToken = null;
            this.accessExpiresAt = Instant.EPOCH;
            this.refreshExpiresAt = Instant.EPOCH;
            this.authCooldownUntil = Instant.EPOCH;
            this.lastNotifiedFailureStatus = null;
            setAuthStatus(AppNotifier.AuthStatus.UNINITIALIZED);
        } finally {
            tokenLock.unlock();
        }
    }

    public void invalidateTokens() {
        invalidateIfTokenPresent();
    }

    public boolean invalidateIfTokenPresent() {
        tokenLock.lock();
        try {
            boolean hadToken = (accessToken != null && !accessToken.isBlank())
                    || (refreshToken != null && !refreshToken.isBlank());
            this.accessToken = null;
            this.refreshToken = null;
            this.accessExpiresAt = Instant.EPOCH;
            this.refreshExpiresAt = Instant.EPOCH;
            if (hadToken) {
                this.authCooldownUntil = Instant.EPOCH;
            }
            return hadToken;
        } finally {
            tokenLock.unlock();
        }
    }

    public void invalidateAccessTokenOnly() {
        this.accessToken = null;
        this.accessExpiresAt = Instant.EPOCH;
    }

    private String authenticateFresh() {
        String clientId = authProperties.getClientId();
        String clientSecret = authProperties.getClientSecret();
        if (clientId == null || clientId.isBlank() || clientSecret == null || clientSecret.isBlank()) {
            recordFailureState(
                    AppNotifier.AuthStatus.MISSING_CREDENTIALS,
                    "Counter agent clientId/clientSecret are not configured under qms.auth.*",
                    "اعتبارنامه کلاینت باجه (client-id / client-secret) تنظیم نشده است."
            );
            return null;
        }

        try {
            String payloadJson = jsonMapper.writeValueAsString(Map.of(
                    "clientId", clientId.trim(),
                    "clientSecret", clientSecret
            ));
            HttpResponse<String> response = sendAuthPost("/api/v1/auth/agent/token", payloadJson);
            if (response.statusCode() >= 200 && response.statusCode() < 300) {
                String token = applyTokenResponse(response.body());
                if (token == null) {
                    recordFailureState(
                            AppNotifier.AuthStatus.AUTH_REJECTED,
                            "Agent authentication response lacked a valid access token",
                            "احراز هویت باجه با خطا مواجه شد."
                    );
                }
                return token;
            }
            recordFailureState(
                    AppNotifier.AuthStatus.AUTH_REJECTED,
                    "Agent authentication rejected by server with HTTP " + response.statusCode(),
                    "احراز هویت باجه با خطا مواجه شد (کد " + response.statusCode() + ")."
            );
            return null;
        } catch (Exception ex) {
            recordFailureState(
                    AppNotifier.AuthStatus.NETWORK_ERROR,
                    "Failed to authenticate counter agent against " + serverBaseUrl + ": " + ex.getMessage(),
                    "امکان برقراری ارتباط با سرور برای احراز هویت باجه وجود ندارد."
            );
            return null;
        }
    }

    private boolean isFailureCooldownActive(Instant now) {
        return authStatus != AppNotifier.AuthStatus.AUTHENTICATED
                && authStatus != AppNotifier.AuthStatus.UNVERIFIED
                && authStatus != AppNotifier.AuthStatus.UNINITIALIZED
                && now.isBefore(authCooldownUntil);
    }

    private void recordFailureState(
            AppNotifier.AuthStatus status,
            String logMessage,
            String trayMessage) {
        long cooldownSeconds = Math.max(authProperties.getFailureCooldownSeconds(), 0L);
        this.authCooldownUntil = cooldownSeconds > 0
                ? Instant.now().plusSeconds(cooldownSeconds)
                : Instant.EPOCH;
        setAuthStatus(status);
        if (lastNotifiedFailureStatus != status) {
            lastNotifiedFailureStatus = status;
            if (status == AppNotifier.AuthStatus.MISSING_CREDENTIALS) {
                LOGGER.warn("{} (next retry in {}s)", logMessage, cooldownSeconds);
            } else {
                LOGGER.error("{} (next retry in {}s)", logMessage, cooldownSeconds);
            }
            AppNotifier.notify("خطای احراز هویت", trayMessage, TrayIcon.MessageType.ERROR);
        } else {
            LOGGER.warn("{} (cooldown {}s active; tray notification suppressed)", logMessage, cooldownSeconds);
        }
    }

    private void setAuthStatus(AppNotifier.AuthStatus newStatus) {
        if (this.authStatus != newStatus) {
            this.authStatus = newStatus;
            AppNotifier.updateAuthStatus(newStatus);
        }
    }

    private boolean tryRefreshToken() {
        try {
            String payloadJson = jsonMapper.writeValueAsString(Map.of("refreshToken", refreshToken));
            HttpResponse<String> response = sendAuthPost("/api/v1/auth/agent/refresh", payloadJson);
            if (response.statusCode() >= 200 && response.statusCode() < 300) {
                return applyTokenResponse(response.body()) != null;
            }
            LOGGER.warn("Agent token refresh rejected (HTTP {}), falling back to full re-authentication", response.statusCode());
            this.refreshToken = null;
            this.refreshExpiresAt = Instant.EPOCH;
            return false;
        } catch (Exception ex) {
            LOGGER.warn("Agent token refresh failed: {}", ex.getMessage());
            this.refreshToken = null;
            this.refreshExpiresAt = Instant.EPOCH;
            return false;
        }
    }

    private HttpResponse<String> sendAuthPost(String path, String jsonBody) throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(serverBaseUrl + path))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .header("X-Client-Type", "COUNTER_APP")
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8))
                .build();
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private String applyTokenResponse(String rawJson) throws Exception {
        if (rawJson == null || rawJson.isBlank()) {
            return null;
        }
        JsonNode root = jsonMapper.readTree(rawJson);
        if (!root.path("succeed").asBoolean(false)) {
            LOGGER.warn("Agent auth endpoint returned succeed=false (statusCode={})", root.path("statusCode").asInt());
            return null;
        }
        JsonNode payload = root.path("payload");
        String newAccess = payload.path("accessToken").asString("");
        if (newAccess.isBlank()) {
            return null;
        }
        String newRefresh = payload.path("refreshToken").asString("");
        long accessExpMs = payload.path("accessExpiresAtEpochMs").asLong(0L);
        long refreshExpMs = payload.path("refreshExpiresAtEpochMs").asLong(0L);

        this.accessToken = newAccess;
        this.refreshToken = newRefresh.isBlank() ? null : newRefresh;
        this.accessExpiresAt = accessExpMs > 0
                ? Instant.ofEpochMilli(accessExpMs)
                : Instant.now().plusSeconds(1800);
        this.refreshExpiresAt = refreshExpMs > 0
                ? Instant.ofEpochMilli(refreshExpMs)
                : Instant.now().plusSeconds(43200);
        this.authCooldownUntil = Instant.EPOCH;
        this.lastNotifiedFailureStatus = null;
        setAuthStatus(AppNotifier.AuthStatus.AUTHENTICATED);
        return this.accessToken;
    }

    private static String normalizeBaseUrl(String raw) {
        if (raw == null || raw.isBlank()) {
            return "http://localhost:6600";
        }
        String trimmed = raw.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }
}
