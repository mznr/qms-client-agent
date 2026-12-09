package com.zafta.client.agent.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Injects Windows DPAPI-protected counter settings ({@code zafta.counter.id},
 * {@code qms.server.url}) and machine credentials ({@code qms.auth.client-id},
 * {@code qms.auth.client-secret}) into Spring's {@link ConfigurableEnvironment}
 * prior to OpenFeign proxy creation and {@code @Value} bean injection.
 */
public final class DpapiVaultEnvironmentLoader {

    private static final Logger LOGGER = LoggerFactory.getLogger(DpapiVaultEnvironmentLoader.class);
    public static final String PROPERTY_SOURCE_NAME = "dpapiAgentVault";

    private DpapiVaultEnvironmentLoader() {
    }

    public static void applyVaultProperties(ConfigurableEnvironment environment) {
        applyVaultProperties(environment, new AgentCredentialVaultService());
    }

    public static void applyVaultProperties(
            ConfigurableEnvironment environment,
            AgentCredentialVaultService vaultService) {
        if (environment == null || vaultService == null) {
            return;
        }
        Optional<AgentCredentialVaultService.LoadedCredentials> credsOpt = vaultService.loadCredentials();
        if (credsOpt.isEmpty()) {
            return;
        }
        AgentCredentialVaultService.LoadedCredentials creds = credsOpt.get();
        Map<String, Object> overrides = new LinkedHashMap<>();
        putIfPresent(overrides, "zafta.counter.id", creds.counterId());
        putIfPresent(overrides, "qms.server.url", creds.serverUrl());
        putIfPresent(overrides, "qms.auth.client-id", creds.clientId());
        putIfPresent(overrides, "qms.auth.client-secret", creds.clientSecret());

        if (!overrides.isEmpty()) {
            environment.getPropertySources().remove(PROPERTY_SOURCE_NAME);
            environment.getPropertySources().addFirst(new MapPropertySource(PROPERTY_SOURCE_NAME, overrides));
            LOGGER.info("Applied {} DPAPI vault property override(s) from {}",
                    overrides.size(), creds.sourcePath());
        }
    }

    private static void putIfPresent(Map<String, Object> map, String key, String value) {
        if (value != null && !value.isBlank()) {
            map.put(key, value.trim());
        }
    }
}
