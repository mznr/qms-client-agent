package com.zafta.client.agent.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Single runtime source of truth for counter settings ({@code counterId}, {@code serverUrl})
 * and agent credentials ({@code clientId}, {@code clientSecret}), resolving DPAPI vault values
 * first and falling back to environment variables / read-only {@code config/application.yml}.
 */
@Component
public class AgentRuntimeSettingsService {

    private static final Logger LOGGER = LoggerFactory.getLogger(AgentRuntimeSettingsService.class);
    private static final int DEFAULT_COUNTER_ID = 1;
    private static final String DEFAULT_SERVER_URL = "http://localhost:6600";

    private final AgentCredentialVaultService vaultService;
    private final FallbackYamlConfigReader fallbackReader;
    private final QmsAuthProperties authProperties;
    private final Environment environment;

    private volatile int counterId = DEFAULT_COUNTER_ID;
    private volatile String serverUrl = DEFAULT_SERVER_URL;

    @Autowired
    public AgentRuntimeSettingsService(
            AgentCredentialVaultService vaultService,
            FallbackYamlConfigReader fallbackReader,
            QmsAuthProperties authProperties,
            Environment environment) {
        this.vaultService = vaultService;
        this.fallbackReader = fallbackReader;
        this.authProperties = authProperties;
        this.environment = environment;
        reloadFromSources();
    }

    public int getCounterId() {
        return counterId;
    }

    public String getServerUrl() {
        return serverUrl;
    }

    public synchronized void reloadFromSources() {
        Optional<AgentCredentialVaultService.LoadedCredentials> vaultOpt = vaultService.loadCredentials();
        ApplicationSettings yamlDefaults = fallbackReader != null ? fallbackReader.load() : null;

        String rawCounterId = firstNonBlank(
                vaultOpt.map(AgentCredentialVaultService.LoadedCredentials::counterId).orElse(null),
                getEnvProperty("zafta.counter.id"),
                yamlDefaults != null ? yamlDefaults.getCounterId() : null
        );
        this.counterId = parsePositiveCounterId(rawCounterId, DEFAULT_COUNTER_ID);

        String rawServerUrl = firstNonBlank(
                vaultOpt.map(AgentCredentialVaultService.LoadedCredentials::serverUrl).orElse(null),
                getEnvProperty("qms.server.url"),
                yamlDefaults != null ? yamlDefaults.getServerUrl() : null,
                DEFAULT_SERVER_URL
        );
        this.serverUrl = normalizeUrl(rawServerUrl);

        if (authProperties != null) {
            vaultOpt.ifPresent(creds -> {
                if (creds.clientId() != null && !creds.clientId().isBlank()) {
                    authProperties.setClientId(creds.clientId().trim());
                }
                if (creds.clientSecret() != null && !creds.clientSecret().isBlank()) {
                    authProperties.setClientSecret(creds.clientSecret().trim());
                }
            });
        }

        LOGGER.info("Resolved runtime agent settings: counterId={}, serverUrl={}, clientId={}",
                this.counterId,
                this.serverUrl,
                authProperties != null && authProperties.getClientId() != null ? authProperties.getClientId() : "");
    }

    public synchronized void applyRuntimeUpdate(
            int newCounterId,
            String newServerUrl,
            String newClientId,
            String newClientSecret) {
        if (newCounterId > 0) {
            this.counterId = newCounterId;
        }
        if (newServerUrl != null && !newServerUrl.isBlank()) {
            this.serverUrl = normalizeUrl(newServerUrl);
        }
        if (authProperties != null) {
            if (newClientId != null && !newClientId.isBlank()) {
                authProperties.setClientId(newClientId.trim());
            }
            if (newClientSecret != null && !newClientSecret.isBlank()) {
                authProperties.setClientSecret(newClientSecret.trim());
            }
        }
    }

    private String getEnvProperty(String key) {
        return environment != null ? environment.getProperty(key) : null;
    }

    private static int parsePositiveCounterId(String raw, int fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            int parsed = Integer.parseInt(raw.trim());
            return parsed > 0 ? parsed : fallback;
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private static String normalizeUrl(String raw) {
        if (raw == null || raw.isBlank()) {
            return DEFAULT_SERVER_URL;
        }
        String trimmed = raw.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    private static String firstNonBlank(String... candidates) {
        if (candidates == null) {
            return null;
        }
        for (String c : candidates) {
            if (c != null && !c.isBlank()) {
                return c.trim();
            }
        }
        return null;
    }
}
