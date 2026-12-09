package com.zafta.client.agent.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Stores and verifies the Settings UI access password hash inside an independent
 * Windows DPAPI vault ({@code settings-auth.dpapi}) using PBKDF2-HMAC-SHA256.
 *
 * <p>Lookup precedence:
 * <ol>
 *   <li>User vault: {@code %LOCALAPPDATA%\Zafta\client-agent\settings-auth.dpapi}</li>
 *   <li>Machine/portable vault: {@code ./config/settings-auth.dpapi} or {@code ./app/config/settings-auth.dpapi}</li>
 * </ol>
 */
public class SettingsPasswordVaultService {

    private static final Logger LOGGER = LoggerFactory.getLogger(SettingsPasswordVaultService.class);

    public static final String VAULT_FILE_NAME = "settings-auth.dpapi";
    public static final String PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256";
    public static final int PBKDF2_ITERATIONS = 120_000;
    private static final int SALT_BYTES = 16;
    private static final int KEY_BITS = 256;
    private static final String VAULT_FORMAT = "DPAPI";
    private static final String RECORD_TYPE = "SETTINGS_PASSWORD";
    private static final int RECORD_VERSION = 1;

    private final DpapiCredentialProtector protector;
    private final Path userVaultPath;
    private final List<Path> machineVaultPaths;
    private final ObjectMapper objectMapper;
    private final SecureRandom secureRandom = new SecureRandom();

    public SettingsPasswordVaultService() {
        this(
                new DpapiCredentialProtector(),
                resolveDefaultUserVaultPath(),
                resolveDefaultMachineVaultPaths()
        );
    }

    public SettingsPasswordVaultService(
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

    public boolean isPasswordConfigured() {
        return loadPasswordRecord().isPresent();
    }

    public boolean verifyPassword(char[] candidatePassword) {
        if (candidatePassword == null || candidatePassword.length == 0) {
            return false;
        }
        Optional<StoredPasswordRecord> storedOpt = loadPasswordRecord();
        if (storedOpt.isEmpty()) {
            return false;
        }
        StoredPasswordRecord stored = storedOpt.get();
        byte[] derived = null;
        try {
            byte[] salt = Base64.getDecoder().decode(stored.saltBase64());
            byte[] expectedHash = Base64.getDecoder().decode(stored.hashBase64());
            derived = derivePbkdf2(candidatePassword, salt, stored.iterations(), expectedHash.length * 8);
            return MessageDigest.isEqual(derived, expectedHash);
        } catch (Exception ex) {
            LOGGER.warn("Settings password verification failed cleanly: {}", ex.getMessage());
            return false;
        } finally {
            if (derived != null) {
                Arrays.fill(derived, (byte) 0);
            }
        }
    }

    public void setInitialPassword(char[] newPassword, char[] confirmPassword, String contextIdentifier) {
        if (isPasswordConfigured()) {
            throw new IllegalStateException("رمز عبور تنظیمات قبلاً تعیین شده است. از گزینه تغییر رمز استفاده نمایید.");
        }
        validateNewPasswordAndConfirm(newPassword, confirmPassword, contextIdentifier);
        savePasswordHashToPath(
                newPassword,
                userVaultPath,
                DpapiCredentialProtector.Scope.CURRENT_USER
        );
    }

    public void changePassword(
            char[] currentPassword,
            char[] newPassword,
            char[] confirmPassword,
            String contextIdentifier) {
        if (!isPasswordConfigured()) {
            throw new IllegalStateException("هنوز رمز عبوری تعیین نشده است.");
        }
        if (currentPassword == null || currentPassword.length == 0) {
            throw new IllegalArgumentException("وارد کردن رمز عبور فعلی الزامی است.");
        }
        if (!verifyPassword(currentPassword)) {
            throw new IllegalArgumentException("رمز عبور فعلی اشتباه است.");
        }
        validateNewPasswordAndConfirm(newPassword, confirmPassword, contextIdentifier);
        if (Arrays.equals(currentPassword, newPassword)) {
            throw new IllegalArgumentException("رمز عبور جدید نباید با رمز عبور فعلی یکسان باشد.");
        }
        savePasswordHashToPath(
                newPassword,
                userVaultPath,
                DpapiCredentialProtector.Scope.CURRENT_USER
        );
    }

    public void savePasswordHashToPath(
            char[] rawPassword,
            Path targetPath,
            DpapiCredentialProtector.Scope scope) {
        if (rawPassword == null || rawPassword.length == 0) {
            throw new IllegalArgumentException("رمز عبور نمی‌تواند خالی باشد.");
        }
        Objects.requireNonNull(targetPath, "targetPath must not be null");
        DpapiCredentialProtector.Scope effectiveScope = scope == null
                ? DpapiCredentialProtector.Scope.CURRENT_USER
                : scope;

        byte[] salt = new byte[SALT_BYTES];
        secureRandom.nextBytes(salt);
        byte[] derived = null;
        try {
            derived = derivePbkdf2(rawPassword, salt, PBKDF2_ITERATIONS, KEY_BITS);
            Map<String, Object> recordPayload = new LinkedHashMap<>();
            recordPayload.put("version", RECORD_VERSION);
            recordPayload.put("type", RECORD_TYPE);
            recordPayload.put("algorithm", PBKDF2_ALGORITHM);
            recordPayload.put("iterations", PBKDF2_ITERATIONS);
            recordPayload.put("saltBase64", Base64.getEncoder().encodeToString(salt));
            recordPayload.put("hashBase64", Base64.getEncoder().encodeToString(derived));

            String payloadJson = objectMapper.writeValueAsString(recordPayload);
            String cipherBase64 = protector.protectToBase64(payloadJson, effectiveScope);

            Map<String, Object> envelope = new LinkedHashMap<>();
            envelope.put("version", RECORD_VERSION);
            envelope.put("format", VAULT_FORMAT);
            envelope.put("scope", effectiveScope.getLabel());
            envelope.put("data", cipherBase64);
            String envelopeJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(envelope);

            writeAtomically(targetPath, envelopeJson);
            LOGGER.info("Saved DPAPI settings password hash ({}) to {}",
                    effectiveScope.getLabel(), targetPath.toAbsolutePath());
        } finally {
            Arrays.fill(salt, (byte) 0);
            if (derived != null) {
                Arrays.fill(derived, (byte) 0);
            }
        }
    }

    private void validateNewPasswordAndConfirm(
            char[] newPassword,
            char[] confirmPassword,
            String contextIdentifier) {
        if (newPassword == null || newPassword.length == 0) {
            throw new IllegalArgumentException("وارد کردن رمز عبور جدید الزامی است.");
        }
        if (confirmPassword == null || !Arrays.equals(newPassword, confirmPassword)) {
            throw new IllegalArgumentException("رمز عبور جدید و تکرار آن مطابقت ندارند.");
        }
        List<String> violations = SettingsPasswordPolicy.validate(newPassword, contextIdentifier);
        if (!violations.isEmpty()) {
            throw new IllegalArgumentException(String.join("\n", violations));
        }
    }

    private Optional<StoredPasswordRecord> loadPasswordRecord() {
        if (!protector.isSupportedOs()) {
            return Optional.empty();
        }
        if (Files.isRegularFile(userVaultPath)) {
            Optional<StoredPasswordRecord> userRec = readRecordFile(userVaultPath, "user DPAPI settings vault");
            if (userRec.isPresent()) {
                return userRec;
            }
        }
        for (Path candidate : machineVaultPaths) {
            if (Files.isRegularFile(candidate)) {
                Optional<StoredPasswordRecord> machineRec = readRecordFile(candidate, "machine DPAPI settings vault");
                if (machineRec.isPresent()) {
                    return machineRec;
                }
            }
        }
        return Optional.empty();
    }

    private Optional<StoredPasswordRecord> readRecordFile(Path path, String sourceLabel) {
        try {
            String rawContent = Files.readString(path, StandardCharsets.UTF_8).trim();
            if (rawContent.isEmpty()) {
                return Optional.empty();
            }
            String cipherBase64;
            if (rawContent.startsWith("{")) {
                JsonNode envelope = objectMapper.readTree(rawContent);
                if (!VAULT_FORMAT.equalsIgnoreCase(envelope.path("format").asString(""))) {
                    LOGGER.warn("Unsupported format in {}", path.toAbsolutePath());
                    return Optional.empty();
                }
                cipherBase64 = envelope.path("data").asString("");
            } else {
                cipherBase64 = rawContent;
            }
            if (cipherBase64.isBlank()) {
                return Optional.empty();
            }
            String decryptedJson = protector.unprotectFromBase64(cipherBase64);
            JsonNode payload = objectMapper.readTree(decryptedJson);
            if (!RECORD_TYPE.equals(payload.path("type").asString(""))) {
                LOGGER.warn("Unexpected payload type in {}", path.toAbsolutePath());
                return Optional.empty();
            }
            int iterations = payload.path("iterations").asInt(0);
            String saltB64 = payload.path("saltBase64").asString("");
            String hashB64 = payload.path("hashBase64").asString("");
            if (iterations < 10_000 || saltB64.isBlank() || hashB64.isBlank()) {
                return Optional.empty();
            }
            LOGGER.debug("Loaded DPAPI settings password metadata from {} ({})", sourceLabel, path.toAbsolutePath());
            return Optional.of(new StoredPasswordRecord(iterations, saltB64, hashB64));
        } catch (Exception ex) {
            LOGGER.warn("Could not read settings password vault at {}: {}", path.toAbsolutePath(), ex.getMessage());
            return Optional.empty();
        }
    }

    private static byte[] derivePbkdf2(char[] password, byte[] salt, int iterations, int keyBits) {
        PBEKeySpec spec = new PBEKeySpec(password, salt, iterations, keyBits);
        try {
            SecretKeyFactory factory = SecretKeyFactory.getInstance(PBKDF2_ALGORITHM);
            return factory.generateSecret(spec).getEncoded();
        } catch (Exception ex) {
            throw new IllegalStateException("PBKDF2 password hashing failed: " + ex.getMessage(), ex);
        } finally {
            spec.clearPassword();
        }
    }

    private static void writeAtomically(Path targetPath, String content) {
        Path absTarget = targetPath.toAbsolutePath();
        Path parent = absTarget.getParent();
        try {
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path tempFile = parent != null
                    ? parent.resolve(absTarget.getFileName().toString() + ".tmp")
                    : Path.of(absTarget.toString() + ".tmp");
            try {
                Files.writeString(tempFile, content, StandardCharsets.UTF_8);
                try {
                    Files.move(tempFile, absTarget, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException atomicEx) {
                    Files.move(tempFile, absTarget, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(tempFile);
            }
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to write DPAPI settings password vault to " + absTarget, ex);
        }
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

    private record StoredPasswordRecord(int iterations, String saltBase64, String hashBase64) {
    }
}
