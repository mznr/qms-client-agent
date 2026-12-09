package com.zafta.client.agent.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Loads and stores protected agent configuration and credentials
 * ({@code zafta.counter.id}, {@code qms.server.url}, {@code qms.auth.client-id},
 * and {@code qms.auth.client-secret}) inside a Windows DPAPI-protected vault file.
 *
 * <p>Lookup precedence:
 * <ol>
 *   <li>User-scoped vault: {@code %LOCALAPPDATA%\Zafta\client-agent\agent-credentials.dpapi}</li>
 *   <li>Machine/portable vault: {@code ./config/agent-credentials.dpapi} or {@code ./app/config/agent-credentials.dpapi}</li>
 * </ol>
 */
@Component
public class AgentCredentialVaultService {

    private static final Logger LOGGER = LoggerFactory.getLogger(AgentCredentialVaultService.class);

    public static final String VAULT_FILE_NAME = "agent-credentials.dpapi";
    private static final String VAULT_FORMAT = "DPAPI";
    private static final int VAULT_VERSION = 1;

    private final DpapiCredentialProtector protector;
    private final Path userVaultPath;
    private final List<Path> machineVaultPaths;
    private final ObjectMapper objectMapper;

    public AgentCredentialVaultService() {
        this(
                new DpapiCredentialProtector(),
                resolveDefaultUserVaultPath(),
                resolveDefaultMachineVaultPaths()
        );
    }

    public AgentCredentialVaultService(
            DpapiCredentialProtector protector,
            Path userVaultPath,
            List<Path> machineVaultPaths) {
        this.protector = Objects.requireNonNull(protector, "protector must not be null");
        this.userVaultPath = Objects.requireNonNull(userVaultPath, "userVaultPath must not be null");
        this.machineVaultPaths = List.copyOf(Objects.requireNonNull(machineVaultPaths, "machineVaultPaths must not be null"));
        this.objectMapper = JsonMapper.builder().build();
    }

    public Path getUserVaultPath() {
        return userVaultPath;
    }

    public Optional<LoadedCredentials> loadCredentials() {
        if (!protector.isSupportedOs()) {
            LOGGER.debug("Skipping DPAPI vault lookup on non-Windows host");
            return Optional.empty();
        }

        if (Files.isRegularFile(userVaultPath)) {
            Optional<LoadedCredentials> userCreds = readVaultFile(userVaultPath, "user DPAPI vault");
            if (userCreds.isPresent()) {
                return userCreds;
            }
        }

        for (Path candidate : machineVaultPaths) {
            if (Files.isRegularFile(candidate)) {
                Optional<LoadedCredentials> machineCreds = readVaultFile(candidate, "machine/portable DPAPI vault");
                if (machineCreds.isPresent()) {
                    return machineCreds;
                }
            }
        }

        return Optional.empty();
    }

    public LoadedCredentials saveUserCredentials(String clientId, String clientSecret) {
        String normalizedId = normalizeRequired(clientId, "Client ID");
        String normalizedSecret = normalizeRequired(clientSecret, "Client Secret");
        Optional<LoadedCredentials> existing = loadCredentials();
        String existingCounterId = existing.map(LoadedCredentials::counterId).orElse("");
        String existingServerUrl = existing.map(LoadedCredentials::serverUrl).orElse("");
        saveToPath(
                existingCounterId,
                existingServerUrl,
                normalizedId,
                normalizedSecret,
                userVaultPath,
                DpapiCredentialProtector.Scope.CURRENT_USER
        );
        return new LoadedCredentials(
                existingCounterId,
                existingServerUrl,
                normalizedId,
                normalizedSecret,
                userVaultPath.toAbsolutePath().toString(),
                DpapiCredentialProtector.Scope.CURRENT_USER
        );
    }

    /**
     * Saves credentials to the user's {@code %LOCALAPPDATA%} DPAPI vault while preserving
     * stored {@code counterId}, {@code serverUrl}, and (when {@code maybeNewSecret} is blank)
     * existing {@code clientSecret}.
     */
    public LoadedCredentials saveUserCredentialsPreservingSecret(
            String clientId,
            String maybeNewSecret,
            String fallbackExistingSecret) {
        Optional<LoadedCredentials> existing = loadCredentials();
        String existingCounterId = existing.map(LoadedCredentials::counterId).orElse("");
        String existingServerUrl = existing.map(LoadedCredentials::serverUrl).orElse("");
        String normalizedId = normalizeRequired(clientId, "Client ID");
        String effectiveSecret = resolveEffectiveSecret(maybeNewSecret, existing.orElse(null), fallbackExistingSecret);
        if (effectiveSecret.isEmpty()) {
            throw new IllegalArgumentException("Client Secret must be provided because no secret is currently stored");
        }
        saveToPath(
                existingCounterId,
                existingServerUrl,
                normalizedId,
                effectiveSecret,
                userVaultPath,
                DpapiCredentialProtector.Scope.CURRENT_USER
        );
        return new LoadedCredentials(
                existingCounterId,
                existingServerUrl,
                normalizedId,
                effectiveSecret,
                userVaultPath.toAbsolutePath().toString(),
                DpapiCredentialProtector.Scope.CURRENT_USER
        );
    }

    /**
     * Atomically stores all agent settings ({@code counterId}, {@code serverUrl},
     * {@code clientId}, and {@code clientSecret}) into {@code %LOCALAPPDATA%\Zafta\client-agent\agent-credentials.dpapi}.
     * When {@code maybeNewSecret} is blank and {@code clientId} is non-blank, preserves the stored secret.
     */
    public LoadedCredentials saveUserSettings(
            String counterId,
            String serverUrl,
            String clientId,
            String maybeNewSecret,
            String fallbackExistingSecret) {
        String normalizedCounterId = normalizeRequired(counterId, "Counter ID");
        String normalizedServerUrl = normalizeRequired(serverUrl, "Server URL");
        String normalizedClientId = trimToEmpty(clientId);
        Optional<LoadedCredentials> existing = loadCredentials();
        String effectiveSecret = trimToEmpty(maybeNewSecret);

        if (!effectiveSecret.isEmpty() && normalizedClientId.isEmpty()) {
            throw new IllegalArgumentException("Client ID must not be blank when Client Secret is provided");
        }
        if (!normalizedClientId.isEmpty() && effectiveSecret.isEmpty()) {
            effectiveSecret = resolveEffectiveSecret(maybeNewSecret, existing.orElse(null), fallbackExistingSecret);
            if (effectiveSecret.isEmpty()) {
                throw new IllegalArgumentException("Client Secret must be provided because no secret is currently stored");
            }
        }

        saveToPath(
                normalizedCounterId,
                normalizedServerUrl,
                normalizedClientId,
                effectiveSecret,
                userVaultPath,
                DpapiCredentialProtector.Scope.CURRENT_USER
        );
        return new LoadedCredentials(
                normalizedCounterId,
                normalizedServerUrl,
                normalizedClientId,
                effectiveSecret,
                userVaultPath.toAbsolutePath().toString(),
                DpapiCredentialProtector.Scope.CURRENT_USER
        );
    }

    public void saveCredentialsToPath(
            String clientId,
            String clientSecret,
            Path targetPath,
            DpapiCredentialProtector.Scope scope) {
        saveCredentialsToPath("", "", clientId, clientSecret, targetPath, scope);
    }

    public void saveCredentialsToPath(
            String counterId,
            String serverUrl,
            String clientId,
            String clientSecret,
            Path targetPath,
            DpapiCredentialProtector.Scope scope) {
        String normCounter = trimToEmpty(counterId);
        String normUrl = trimToEmpty(serverUrl);
        String normClientId = trimToEmpty(clientId);
        String normClientSecret = trimToEmpty(clientSecret);
        if (normCounter.isEmpty() && normUrl.isEmpty() && normClientId.isEmpty() && normClientSecret.isEmpty()) {
            throw new IllegalArgumentException("At least one configuration or credential field must be non-blank");
        }
        saveToPath(
                normCounter,
                normUrl,
                normClientId,
                normClientSecret,
                Objects.requireNonNull(targetPath, "targetPath must not be null"),
                scope
        );
    }

    private static String resolveEffectiveSecret(
            String maybeNewSecret,
            LoadedCredentials existing,
            String fallbackExistingSecret) {
        String trimmedNew = trimToEmpty(maybeNewSecret);
        if (!trimmedNew.isEmpty()) {
            return trimmedNew;
        }
        if (existing != null && existing.clientSecret() != null && !existing.clientSecret().isBlank()) {
            return existing.clientSecret().trim();
        }
        return trimToEmpty(fallbackExistingSecret);
    }

    private Optional<LoadedCredentials> readVaultFile(Path path, String sourceLabel) {
        try {
            String rawContent = Files.readString(path, StandardCharsets.UTF_8).trim();
            if (rawContent.isEmpty()) {
                LOGGER.warn("Ignoring empty {} file at {}", sourceLabel, path.toAbsolutePath());
                return Optional.empty();
            }

            String cipherBase64;
            DpapiCredentialProtector.Scope scope = null;
            if (rawContent.startsWith("{")) {
                JsonNode envelope = objectMapper.readTree(rawContent);
                String format = envelope.path("format").asString("");
                if (!VAULT_FORMAT.equalsIgnoreCase(format)) {
                    LOGGER.warn("Unsupported vault format '{}' in {}", format, path.toAbsolutePath());
                    return Optional.empty();
                }
                cipherBase64 = envelope.path("data").asString("");
                String scopeLabel = envelope.path("scope").asString("");
                if ("LocalMachine".equalsIgnoreCase(scopeLabel)) {
                    scope = DpapiCredentialProtector.Scope.LOCAL_MACHINE;
                } else if ("CurrentUser".equalsIgnoreCase(scopeLabel)) {
                    scope = DpapiCredentialProtector.Scope.CURRENT_USER;
                }
            } else {
                cipherBase64 = rawContent;
            }

            if (cipherBase64.isBlank()) {
                LOGGER.warn("Vault file at {} contains no encrypted payload", path.toAbsolutePath());
                return Optional.empty();
            }

            String decryptedJson = protector.unprotectFromBase64(cipherBase64);
            JsonNode payload = objectMapper.readTree(decryptedJson);
            String counterId = payload.path("counterId").asString("").trim();
            String serverUrl = payload.path("serverUrl").asString("").trim();
            String clientId = payload.path("clientId").asString("").trim();
            String clientSecret = payload.path("clientSecret").asString("").trim();

            if (counterId.isEmpty() && serverUrl.isEmpty() && clientId.isEmpty() && clientSecret.isEmpty()) {
                LOGGER.warn("DPAPI vault at {} decrypted cleanly but has no configured fields", path.toAbsolutePath());
                return Optional.empty();
            }

            LOGGER.info("Loaded DPAPI vault configuration (counterId='{}', clientId='{}') from {} ({})",
                    counterId, clientId, sourceLabel, path.toAbsolutePath());
            return Optional.of(new LoadedCredentials(
                    counterId,
                    serverUrl,
                    clientId,
                    clientSecret,
                    path.toAbsolutePath().toString(),
                    scope
            ));
        } catch (Exception ex) {
            LOGGER.warn("Could not read DPAPI vault at {}: {}", path.toAbsolutePath(), ex.getMessage());
            return Optional.empty();
        }
    }

    private void saveToPath(
            String counterId,
            String serverUrl,
            String clientId,
            String clientSecret,
            Path targetPath,
            DpapiCredentialProtector.Scope scope) {
        DpapiCredentialProtector.Scope effectiveScope = scope == null
                ? DpapiCredentialProtector.Scope.CURRENT_USER
                : scope;
        try {
            Map<String, Object> secretPayload = new LinkedHashMap<>();
            secretPayload.put("version", VAULT_VERSION);
            if (!counterId.isEmpty()) {
                secretPayload.put("counterId", counterId);
            }
            if (!serverUrl.isEmpty()) {
                secretPayload.put("serverUrl", serverUrl);
            }
            if (!clientId.isEmpty()) {
                secretPayload.put("clientId", clientId);
            }
            if (!clientSecret.isEmpty()) {
                secretPayload.put("clientSecret", clientSecret);
            }
            String secretJson = objectMapper.writeValueAsString(secretPayload);

            String cipherBase64 = protector.protectToBase64(secretJson, effectiveScope);

            Map<String, Object> envelope = new LinkedHashMap<>();
            envelope.put("version", VAULT_VERSION);
            envelope.put("format", VAULT_FORMAT);
            envelope.put("scope", effectiveScope.getLabel());
            envelope.put("data", cipherBase64);
            String envelopeJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(envelope);

            Path absTarget = targetPath.toAbsolutePath();
            Path parent = absTarget.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }

            Path tempFile = parent != null
                    ? parent.resolve(absTarget.getFileName().toString() + ".tmp")
                    : Path.of(absTarget.toString() + ".tmp");

            try {
                Files.writeString(tempFile, envelopeJson, StandardCharsets.UTF_8);
                try {
                    Files.move(tempFile, absTarget, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException atomicEx) {
                    Files.move(tempFile, absTarget, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(tempFile);
            }

            LOGGER.info("Saved DPAPI vault ({}, counterId='{}', clientId='{}') to {}",
                    effectiveScope.getLabel(), counterId, clientId, absTarget);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to write DPAPI credential vault to " + targetPath.toAbsolutePath(), ex);
        }
    }

    private static String normalizeRequired(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
        return value.trim();
    }

    private static String trimToEmpty(String value) {
        return value == null ? "" : value.trim();
    }

    public static Path resolveDefaultUserVaultPath() {
        String localAppData = System.getenv("LOCALAPPDATA");
        Path baseDir = (localAppData != null && !localAppData.isBlank())
                ? Path.of(localAppData)
                : Path.of(System.getProperty("user.home", "."), "AppData", "Local");
        return baseDir.resolve("Zafta").resolve("client-agent").resolve(VAULT_FILE_NAME);
    }

    public static List<Path> resolveDefaultMachineVaultPaths() {
        return List.of(
                Path.of("config", VAULT_FILE_NAME),
                Path.of("app", "config", VAULT_FILE_NAME)
        );
    }

    public record LoadedCredentials(
            String counterId,
            String serverUrl,
            String clientId,
            String clientSecret,
            String sourcePath,
            DpapiCredentialProtector.Scope scope
    ) {
    }
}
