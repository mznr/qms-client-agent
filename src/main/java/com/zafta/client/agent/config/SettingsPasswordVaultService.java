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
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.LongSupplier;

/**
 * Stores and verifies the Settings UI access password hash and Master Recovery Key
 * inside an independent Windows DPAPI vault ({@code settings-auth.dpapi}) using
 * PBKDF2-HMAC-SHA256, with persisted escalating anti-brute-force lockout.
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
    public static final String LOCKOUT_FILE_NAME = "settings-lockout.dpapi";
    public static final String PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256";
    public static final int PBKDF2_ITERATIONS = 120_000;

    public static final int TIER_1_FAILURES = 5;
    public static final long TIER_1_LOCKOUT_SECONDS = 30L;
    public static final int TIER_2_FAILURES = 8;
    public static final long TIER_2_LOCKOUT_SECONDS = 120L;
    public static final int TIER_3_FAILURES = 10;
    public static final long TIER_3_LOCKOUT_SECONDS = 600L;
    public static final int MAX_PASSWORD_ATTEMPTS = 12;

    public static final int RECOVERY_COOLDOWN_FAILURES = 3;
    public static final long RECOVERY_COOLDOWN_SECONDS = 60L;
    public static final int MAX_RECOVERY_ATTEMPTS = 5;

    private static final int SALT_BYTES = 16;
    private static final int KEY_BITS = 256;
    private static final int RECOVERY_KEY_LENGTH = 25;
    private static final char[] RECOVERY_ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ".toCharArray();

    private static final String VAULT_FORMAT = "DPAPI";
    private static final String RECORD_TYPE = "SETTINGS_PASSWORD";
    private static final String LOCKOUT_RECORD_TYPE = "SETTINGS_LOCKOUT";
    private static final int RECORD_VERSION = 2;

    private final DpapiCredentialProtector protector;
    private final Path userVaultPath;
    private final Path userLockoutPath;
    private final List<Path> machineVaultPaths;
    private final ObjectMapper objectMapper;
    private final SecureRandom secureRandom = new SecureRandom();
    private final LongSupplier epochSecondSupplier;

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
        this(protector, userVaultPath, machineVaultPaths, () -> Instant.now().getEpochSecond());
    }

    public SettingsPasswordVaultService(
            DpapiCredentialProtector protector,
            Path userVaultPath,
            List<Path> machineVaultPaths,
            LongSupplier epochSecondSupplier) {
        this.protector = Objects.requireNonNull(protector, "protector must not be null");
        this.userVaultPath = Objects.requireNonNull(userVaultPath, "userVaultPath must not be null");
        this.userLockoutPath = userVaultPath.toAbsolutePath().resolveSibling(LOCKOUT_FILE_NAME);
        this.machineVaultPaths = List.copyOf(Objects.requireNonNull(machineVaultPaths, "machineVaultPaths must not be null"));
        this.epochSecondSupplier = Objects.requireNonNull(epochSecondSupplier, "epochSecondSupplier must not be null");
        this.objectMapper = JsonMapper.builder().build();
    }

    public Path getUserVaultPath() {
        return userVaultPath;
    }

    public boolean isPasswordConfigured() {
        return loadEffectiveState().isPresent();
    }

    public boolean hasRecoveryKeyConfigured() {
        return loadEffectiveState().map(EffectiveAuthState::hasRecoveryKey).orElse(false);
    }

    public SettingsAuthStatus getAuthStatus() {
        Optional<EffectiveAuthState> stateOpt = loadEffectiveState();
        if (stateOpt.isEmpty()) {
            return new SettingsAuthStatus(false, false, 0, TIER_1_FAILURES, MAX_PASSWORD_ATTEMPTS, 0L, false,
                    0, MAX_RECOVERY_ATTEMPTS, 0L, false);
        }
        EffectiveAuthState state = stateOpt.get();
        long now = epochSecondSupplier.getAsLong();
        long pwCooldown = Math.max(0L, state.lockoutUntilEpochSec() - now);
        long recCooldown = Math.max(0L, state.recoveryLockoutUntilEpochSec() - now);
        int nextThreshold = nextCooldownThreshold(state.failedAttempts());
        int untilCooldown = state.hardLocked() ? 0 : Math.max(0, nextThreshold - state.failedAttempts());
        int untilHardLock = state.hardLocked() ? 0 : Math.max(0, MAX_PASSWORD_ATTEMPTS - state.failedAttempts());
        int recRemaining = state.recoveryHardLocked() ? 0 : Math.max(0, MAX_RECOVERY_ATTEMPTS - state.recoveryFailedAttempts());
        return new SettingsAuthStatus(
                true,
                state.hasRecoveryKey(),
                state.failedAttempts(),
                untilCooldown,
                untilHardLock,
                pwCooldown,
                state.hardLocked(),
                state.recoveryFailedAttempts(),
                recRemaining,
                recCooldown,
                state.recoveryHardLocked()
        );
    }

    public long getRemainingLockoutSeconds() {
        return getAuthStatus().remainingLockoutSeconds();
    }

    public boolean verifyPassword(char[] candidatePassword) {
        if (candidatePassword == null || candidatePassword.length == 0) {
            return false;
        }
        Optional<EffectiveAuthState> stateOpt = loadEffectiveState();
        if (stateOpt.isEmpty()) {
            return false;
        }
        EffectiveAuthState state = stateOpt.get();
        long now = epochSecondSupplier.getAsLong();
        if (state.hardLocked() || state.lockoutUntilEpochSec() > now) {
            return false;
        }

        byte[] derived = null;
        try {
            byte[] salt = Base64.getDecoder().decode(state.record().saltBase64());
            byte[] expectedHash = Base64.getDecoder().decode(state.record().hashBase64());
            derived = derivePbkdf2(candidatePassword, salt, state.record().iterations(), expectedHash.length * 8);
            boolean match = MessageDigest.isEqual(derived, expectedHash);
            if (match) {
                if (state.failedAttempts() > 0 || state.lockoutUntilEpochSec() > 0L || state.hardLocked()) {
                    persistLockoutCounters(
                            state,
                            0,
                            0L,
                            false,
                            state.recoveryFailedAttempts(),
                            state.recoveryLockoutUntilEpochSec(),
                            state.recoveryHardLocked(),
                            now
                    );
                }
                return true;
            }

            int nextFailures = state.failedAttempts() + 1;
            long nextLockoutUntil = 0L;
            boolean nextHardLocked = nextFailures >= MAX_PASSWORD_ATTEMPTS;
            if (!nextHardLocked) {
                long cooldownSec = computePasswordCooldownSeconds(nextFailures);
                if (cooldownSec > 0L) {
                    nextLockoutUntil = now + cooldownSec;
                    LOGGER.warn("SECURITY event=AGENT_SETTINGS_AUTH_TEMP_LOCKOUT attempts={} cooldownSeconds={}", nextFailures, cooldownSec);
                } else {
                    LOGGER.warn("SECURITY event=AGENT_SETTINGS_AUTH_FAILURE attempts={} remainingBeforeHardLock={}",
                            nextFailures, MAX_PASSWORD_ATTEMPTS - nextFailures);
                }
            } else {
                LOGGER.error("SECURITY event=AGENT_SETTINGS_AUTH_HARD_LOCKOUT attempts={}", nextFailures);
            }

            persistLockoutCounters(
                    state,
                    nextFailures,
                    nextLockoutUntil,
                    nextHardLocked,
                    state.recoveryFailedAttempts(),
                    state.recoveryLockoutUntilEpochSec(),
                    state.recoveryHardLocked(),
                    now
            );
            return false;
        } catch (Exception ex) {
            LOGGER.warn("Settings password verification failed cleanly: {}", ex.getMessage());
            return false;
        } finally {
            if (derived != null) {
                Arrays.fill(derived, (byte) 0);
            }
        }
    }

    public char[] setInitialPassword(char[] newPassword, char[] confirmPassword, String contextIdentifier) {
        if (isPasswordConfigured()) {
            throw new IllegalStateException("رمز عبور تنظیمات قبلاً تعیین شده است. از گزینه تغییر رمز استفاده نمایید.");
        }
        validateNewPasswordAndConfirm(newPassword, confirmPassword, contextIdentifier);
        return savePasswordHashToPath(
                newPassword,
                userVaultPath,
                DpapiCredentialProtector.Scope.CURRENT_USER,
                true
        );
    }

    public char[] changePassword(
            char[] currentPassword,
            char[] newPassword,
            char[] confirmPassword,
            String contextIdentifier) {
        if (!isPasswordConfigured()) {
            throw new IllegalStateException("هنوز رمز عبوری تعیین نشده است.");
        }
        SettingsAuthStatus statusBefore = getAuthStatus();
        if (statusBefore.hardLocked()) {
            throw new IllegalStateException("دسترسی رمز عبور به دلیل تلاش‌های ناموفق متعدد مسدود شده است. از گزینه بازیابی با کد بازیابی استفاده کنید.");
        }
        if (statusBefore.remainingLockoutSeconds() > 0L) {
            throw new IllegalStateException("تعداد تلاش ناموفق زیاد بوده است. لطفاً " + statusBefore.remainingLockoutSeconds() + " ثانیه صبر کنید.");
        }
        if (currentPassword == null || currentPassword.length == 0) {
            throw new IllegalArgumentException("وارد کردن رمز عبور فعلی الزامی است.");
        }
        if (!verifyPassword(currentPassword)) {
            SettingsAuthStatus statusAfter = getAuthStatus();
            if (statusAfter.hardLocked()) {
                throw new IllegalStateException("رمز عبور فعلی اشتباه است و دسترسی به دلیل تلاش‌های ناموفق متعدد مسدود شد. از کد بازیابی استفاده کنید.");
            }
            if (statusAfter.remainingLockoutSeconds() > 0L) {
                throw new IllegalStateException("رمز عبور فعلی اشتباه است. دسترسی برای " + statusAfter.remainingLockoutSeconds() + " ثانیه محدود شد.");
            }
            throw new IllegalArgumentException("رمز عبور فعلی اشتباه است.");
        }
        validateNewPasswordAndConfirm(newPassword, confirmPassword, contextIdentifier);
        if (Arrays.equals(currentPassword, newPassword)) {
            throw new IllegalArgumentException("رمز عبور جدید نباید با رمز عبور فعلی یکسان باشد.");
        }
        return savePasswordHashToPath(
                newPassword,
                userVaultPath,
                DpapiCredentialProtector.Scope.CURRENT_USER,
                true
        );
    }

    public char[] resetPasswordWithRecoveryKey(
            char[] recoveryKey,
            char[] newPassword,
            char[] confirmPassword,
            String contextIdentifier) {
        Optional<EffectiveAuthState> stateOpt = loadEffectiveState();
        if (stateOpt.isEmpty()) {
            throw new IllegalStateException("هنوز رمز عبوری تعیین نشده است.");
        }
        EffectiveAuthState state = stateOpt.get();
        if (!state.hasRecoveryKey()) {
            throw new IllegalStateException("برای این نصب کد بازیابی ثبت نشده است. لطفاً از اسکریپت مدیر سیستم استفاده نمایید.");
        }
        long now = epochSecondSupplier.getAsLong();
        if (state.recoveryHardLocked()) {
            throw new IllegalStateException("تعداد تلاش ناموفق برای کد بازیابی به حد مجاز رسیده است. بازیابی فقط توسط مدیر سیستم امکان‌پذیر است.");
        }
        if (state.recoveryLockoutUntilEpochSec() > now) {
            long waitSec = state.recoveryLockoutUntilEpochSec() - now;
            throw new IllegalStateException("تعداد تلاش ناموفق برای کد بازیابی زیاد بوده است. لطفاً " + waitSec + " ثانیه صبر کنید.");
        }
        if (recoveryKey == null || recoveryKey.length == 0) {
            throw new IllegalArgumentException("وارد کردن کد بازیابی الزامی است.");
        }

        char[] normalizedKey = normalizeRecoveryKey(recoveryKey);
        byte[] derived = null;
        try {
            if (normalizedKey.length != RECOVERY_KEY_LENGTH) {
                throw recordFailedRecoveryAttempt(state, now);
            }
            byte[] recSalt = Base64.getDecoder().decode(state.record().recoverySaltBase64());
            byte[] expectedHash = Base64.getDecoder().decode(state.record().recoveryHashBase64());
            derived = derivePbkdf2(normalizedKey, recSalt, state.record().iterations(), expectedHash.length * 8);
            if (!MessageDigest.isEqual(derived, expectedHash)) {
                throw recordFailedRecoveryAttempt(state, now);
            }
        } finally {
            Arrays.fill(normalizedKey, '\0');
            if (derived != null) {
                Arrays.fill(derived, (byte) 0);
            }
        }

        validateNewPasswordAndConfirm(newPassword, confirmPassword, contextIdentifier);
        char[] rotatedRecoveryKey = savePasswordHashToPath(
                newPassword,
                userVaultPath,
                DpapiCredentialProtector.Scope.CURRENT_USER,
                true
        );
        LOGGER.info("SECURITY event=AGENT_SETTINGS_PASSWORD_RECOVERY_SUCCESS");
        return rotatedRecoveryKey;
    }

    public char[] generateRecoveryKeyForExistingRecord(char[] verifiedPassword) {
        if (verifiedPassword == null || verifiedPassword.length == 0) {
            throw new IllegalArgumentException("رمز عبور معتبر برای ارتقای کد بازیابی الزامی است.");
        }
        if (loadEffectiveState().isEmpty()) {
            throw new IllegalStateException("هنوز رمز عبوری تعیین نشده است.");
        }
        if (!verifyPassword(verifiedPassword)) {
            throw new IllegalArgumentException("رمز عبور نادرست است.");
        }
        return savePasswordHashToPath(
                verifiedPassword,
                userVaultPath,
                DpapiCredentialProtector.Scope.CURRENT_USER,
                true
        );
    }

    public void savePasswordHashToPath(
            char[] rawPassword,
            Path targetPath,
            DpapiCredentialProtector.Scope scope) {
        char[] generated = savePasswordHashToPath(rawPassword, targetPath, scope, false);
        if (generated != null) {
            Arrays.fill(generated, '\0');
        }
    }

    public char[] savePasswordHashToPath(
            char[] rawPassword,
            Path targetPath,
            DpapiCredentialProtector.Scope scope,
            boolean generateRecoveryKey) {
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

        char[] formattedRecoveryKey = null;
        char[] normalizedRecoveryKey = null;
        byte[] recSalt = null;
        byte[] recDerived = null;
        try {
            derived = derivePbkdf2(rawPassword, salt, PBKDF2_ITERATIONS, KEY_BITS);
            String recoverySaltB64 = null;
            String recoveryHashB64 = null;
            if (generateRecoveryKey) {
                formattedRecoveryKey = generateFormattedRecoveryKey();
                normalizedRecoveryKey = normalizeRecoveryKey(formattedRecoveryKey);
                recSalt = new byte[SALT_BYTES];
                secureRandom.nextBytes(recSalt);
                recDerived = derivePbkdf2(normalizedRecoveryKey, recSalt, PBKDF2_ITERATIONS, KEY_BITS);
                recoverySaltB64 = Base64.getEncoder().encodeToString(recSalt);
                recoveryHashB64 = Base64.getEncoder().encodeToString(recDerived);
            }

            StoredPasswordRecord record = new StoredPasswordRecord(
                    RECORD_VERSION,
                    UUID.randomUUID().toString(),
                    PBKDF2_ITERATIONS,
                    Base64.getEncoder().encodeToString(salt),
                    Base64.getEncoder().encodeToString(derived),
                    recoverySaltB64,
                    recoveryHashB64,
                    0,
                    0L,
                    false,
                    0,
                    0L,
                    false,
                    epochSecondSupplier.getAsLong()
            );

            writeAuthRecord(targetPath, effectiveScope, record);
            deleteSidecarQuietly();
            LOGGER.info("Saved settings password ({}) successfully", effectiveScope.getLabel());
            return formattedRecoveryKey;
        } finally {
            Arrays.fill(salt, (byte) 0);
            if (derived != null) {
                Arrays.fill(derived, (byte) 0);
            }
            if (normalizedRecoveryKey != null) {
                Arrays.fill(normalizedRecoveryKey, '\0');
            }
            if (recSalt != null) {
                Arrays.fill(recSalt, (byte) 0);
            }
            if (recDerived != null) {
                Arrays.fill(recDerived, (byte) 0);
            }
        }
    }

    private RuntimeException recordFailedRecoveryAttempt(EffectiveAuthState state, long now) {
        int nextRecoveryFails = state.recoveryFailedAttempts() + 1;
        boolean nextRecHardLock = nextRecoveryFails >= MAX_RECOVERY_ATTEMPTS;
        long nextRecCooldownUntil = (!nextRecHardLock && nextRecoveryFails >= RECOVERY_COOLDOWN_FAILURES)
                ? now + RECOVERY_COOLDOWN_SECONDS
                : 0L;

        persistLockoutCounters(
                state,
                state.failedAttempts(),
                state.lockoutUntilEpochSec(),
                state.hardLocked(),
                nextRecoveryFails,
                nextRecCooldownUntil,
                nextRecHardLock,
                now
        );

        if (nextRecHardLock) {
            LOGGER.error("SECURITY event=AGENT_SETTINGS_RECOVERY_HARD_LOCKOUT attempts={}", nextRecoveryFails);
            return new IllegalStateException("کد بازیابی اشتباه است و به دلیل تلاش‌های ناموفق متعدد، بازیابی مسدود شد. از اسکریپت مدیر سیستم استفاده کنید.");
        }
        if (nextRecCooldownUntil > now) {
            LOGGER.warn("SECURITY event=AGENT_SETTINGS_RECOVERY_TEMP_LOCKOUT attempts={} cooldownSeconds={}",
                    nextRecoveryFails, RECOVERY_COOLDOWN_SECONDS);
            return new IllegalStateException("کد بازیابی اشتباه است. بازیابی به مدت " + RECOVERY_COOLDOWN_SECONDS + " ثانیه محدود شد.");
        }
        int remaining = MAX_RECOVERY_ATTEMPTS - nextRecoveryFails;
        LOGGER.warn("SECURITY event=AGENT_SETTINGS_RECOVERY_FAILURE attempts={} remaining={}", nextRecoveryFails, remaining);
        return new IllegalArgumentException("کد بازیابی نامعتبر است. (" + remaining + " تلاش باقی‌مانده)");
    }

    private void persistLockoutCounters(
            EffectiveAuthState current,
            int failedAttempts,
            long lockoutUntilEpochSec,
            boolean hardLocked,
            int recoveryFailedAttempts,
            long recoveryLockoutUntilEpochSec,
            boolean recoveryHardLocked,
            long now) {
        StoredPasswordRecord updated = new StoredPasswordRecord(
                current.record().version(),
                current.record().recordId(),
                current.record().iterations(),
                current.record().saltBase64(),
                current.record().hashBase64(),
                current.record().recoverySaltBase64(),
                current.record().recoveryHashBase64(),
                failedAttempts,
                lockoutUntilEpochSec,
                hardLocked,
                recoveryFailedAttempts,
                recoveryLockoutUntilEpochSec,
                recoveryHardLocked,
                now
        );
        try {
            writeAuthRecord(current.sourcePath(), current.sourceScope(), updated);
            deleteSidecarQuietly();
            return;
        } catch (Exception ex) {
            LOGGER.debug("Primary settings auth vault not writable ({}); using user lockout sidecar", ex.getMessage());
        }

        try {
            Map<String, Object> sidecarPayload = new LinkedHashMap<>();
            sidecarPayload.put("version", RECORD_VERSION);
            sidecarPayload.put("type", LOCKOUT_RECORD_TYPE);
            sidecarPayload.put("recordId", current.record().recordId());
            sidecarPayload.put("failedAttempts", failedAttempts);
            sidecarPayload.put("lockoutUntilEpochSec", lockoutUntilEpochSec);
            sidecarPayload.put("hardLocked", hardLocked);
            sidecarPayload.put("recoveryFailedAttempts", recoveryFailedAttempts);
            sidecarPayload.put("recoveryLockoutUntilEpochSec", recoveryLockoutUntilEpochSec);
            sidecarPayload.put("recoveryHardLocked", recoveryHardLocked);
            sidecarPayload.put("updatedAtEpochSec", now);

            String payloadJson = objectMapper.writeValueAsString(sidecarPayload);
            String cipherBase64 = protector.protectToBase64(payloadJson, DpapiCredentialProtector.Scope.CURRENT_USER);
            Map<String, Object> envelope = new LinkedHashMap<>();
            envelope.put("version", RECORD_VERSION);
            envelope.put("format", VAULT_FORMAT);
            envelope.put("scope", DpapiCredentialProtector.Scope.CURRENT_USER.getLabel());
            envelope.put("data", cipherBase64);
            writeAtomically(userLockoutPath, objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(envelope));
        } catch (Exception sidecarEx) {
            LOGGER.warn("Failed to persist settings lockout sidecar cleanly: {}", sidecarEx.getMessage());
        }
    }

    private void writeAuthRecord(
            Path targetPath,
            DpapiCredentialProtector.Scope scope,
            StoredPasswordRecord record) {
        Map<String, Object> recordPayload = new LinkedHashMap<>();
        recordPayload.put("version", Math.max(RECORD_VERSION, record.version()));
        recordPayload.put("type", RECORD_TYPE);
        recordPayload.put("recordId", record.recordId());
        recordPayload.put("algorithm", PBKDF2_ALGORITHM);
        recordPayload.put("iterations", record.iterations());
        recordPayload.put("saltBase64", record.saltBase64());
        recordPayload.put("hashBase64", record.hashBase64());
        if (record.recoverySaltBase64() != null && !record.recoverySaltBase64().isBlank()
                && record.recoveryHashBase64() != null && !record.recoveryHashBase64().isBlank()) {
            recordPayload.put("recoverySaltBase64", record.recoverySaltBase64());
            recordPayload.put("recoveryHashBase64", record.recoveryHashBase64());
        }
        recordPayload.put("failedAttempts", record.failedAttempts());
        recordPayload.put("lockoutUntilEpochSec", record.lockoutUntilEpochSec());
        recordPayload.put("hardLocked", record.hardLocked());
        recordPayload.put("recoveryFailedAttempts", record.recoveryFailedAttempts());
        recordPayload.put("recoveryLockoutUntilEpochSec", record.recoveryLockoutUntilEpochSec());
        recordPayload.put("recoveryHardLocked", record.recoveryHardLocked());
        recordPayload.put("updatedAtEpochSec", record.updatedAtEpochSec());

        String payloadJson = objectMapper.writeValueAsString(recordPayload);
        String cipherBase64 = protector.protectToBase64(payloadJson, scope);

        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("version", RECORD_VERSION);
        envelope.put("format", VAULT_FORMAT);
        envelope.put("scope", scope.getLabel());
        envelope.put("data", cipherBase64);
        String envelopeJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(envelope);

        writeAtomically(targetPath, envelopeJson);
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

    private Optional<EffectiveAuthState> loadEffectiveState() {
        if (!protector.isSupportedOs()) {
            return Optional.empty();
        }
        Optional<LoadedFile> loadedOpt = Optional.empty();
        if (Files.isRegularFile(userVaultPath)) {
            loadedOpt = readRecordFile(userVaultPath, "user DPAPI settings vault");
        }
        if (loadedOpt.isEmpty()) {
            for (Path candidate : machineVaultPaths) {
                if (Files.isRegularFile(candidate)) {
                    Optional<LoadedFile> machineRec = readRecordFile(candidate, "machine DPAPI settings vault");
                    if (machineRec.isPresent()) {
                        loadedOpt = machineRec;
                        break;
                    }
                }
            }
        }
        if (loadedOpt.isEmpty()) {
            return Optional.empty();
        }

        LoadedFile loaded = loadedOpt.get();
        StoredPasswordRecord rec = loaded.record();
        int failedAttempts = rec.failedAttempts();
        long lockoutUntil = rec.lockoutUntilEpochSec();
        boolean hardLocked = rec.hardLocked();
        int recFailedAttempts = rec.recoveryFailedAttempts();
        long recLockoutUntil = rec.recoveryLockoutUntilEpochSec();
        boolean recHardLocked = rec.recoveryHardLocked();

        Optional<LockoutSidecar> sidecarOpt = readSidecarForRecord(rec.recordId());
        if (sidecarOpt.isPresent()) {
            LockoutSidecar sidecar = sidecarOpt.get();
            failedAttempts = Math.max(failedAttempts, sidecar.failedAttempts());
            lockoutUntil = Math.max(lockoutUntil, sidecar.lockoutUntilEpochSec());
            hardLocked = hardLocked || sidecar.hardLocked();
            recFailedAttempts = Math.max(recFailedAttempts, sidecar.recoveryFailedAttempts());
            recLockoutUntil = Math.max(recLockoutUntil, sidecar.recoveryLockoutUntilEpochSec());
            recHardLocked = recHardLocked || sidecar.recoveryHardLocked();
        }

        boolean hasRecKey = rec.recoverySaltBase64() != null && !rec.recoverySaltBase64().isBlank()
                && rec.recoveryHashBase64() != null && !rec.recoveryHashBase64().isBlank();

        return Optional.of(new EffectiveAuthState(
                loaded.sourcePath(),
                loaded.sourceScope(),
                rec,
                hasRecKey,
                failedAttempts,
                lockoutUntil,
                hardLocked,
                recFailedAttempts,
                recLockoutUntil,
                recHardLocked
        ));
    }

    private Optional<LoadedFile> readRecordFile(Path path, String sourceLabel) {
        try {
            String rawContent = Files.readString(path, StandardCharsets.UTF_8).trim();
            if (rawContent.isEmpty()) {
                return Optional.empty();
            }
            String cipherBase64;
            DpapiCredentialProtector.Scope scope = DpapiCredentialProtector.Scope.CURRENT_USER;
            if (rawContent.startsWith("{")) {
                JsonNode envelope = objectMapper.readTree(rawContent);
                if (!VAULT_FORMAT.equalsIgnoreCase(envelope.path("format").asString(""))) {
                    LOGGER.warn("Unsupported format in {}", sourceLabel);
                    return Optional.empty();
                }
                if ("LocalMachine".equalsIgnoreCase(envelope.path("scope").asString(""))) {
                    scope = DpapiCredentialProtector.Scope.LOCAL_MACHINE;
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
                LOGGER.warn("Unexpected payload type in {}", sourceLabel);
                return Optional.empty();
            }
            int iterations = payload.path("iterations").asInt(0);
            String saltB64 = payload.path("saltBase64").asString("");
            String hashB64 = payload.path("hashBase64").asString("");
            if (iterations < 10_000 || saltB64.isBlank() || hashB64.isBlank()) {
                return Optional.empty();
            }
            int version = payload.path("version").asInt(1);
            String recordId = payload.path("recordId").asString("");
            if (recordId.isBlank()) {
                recordId = legacyRecordId(saltB64, hashB64);
            }
            String recoverySaltBase64 = emptyToNull(payload.path("recoverySaltBase64").asString(""));
            String recoveryHashBase64 = emptyToNull(payload.path("recoveryHashBase64").asString(""));
            int failedAttempts = Math.max(0, payload.path("failedAttempts").asInt(0));
            long lockoutUntil = Math.max(0L, payload.path("lockoutUntilEpochSec").asLong(0L));
            boolean hardLocked = payload.path("hardLocked").asBoolean(false);
            int recFailed = Math.max(0, payload.path("recoveryFailedAttempts").asInt(0));
            long recLockoutUntil = Math.max(0L, payload.path("recoveryLockoutUntilEpochSec").asLong(0L));
            boolean recHardLocked = payload.path("recoveryHardLocked").asBoolean(false);
            long updatedAt = Math.max(0L, payload.path("updatedAtEpochSec").asLong(0L));

            return Optional.of(new LoadedFile(
                    path,
                    scope,
                    new StoredPasswordRecord(
                            version,
                            recordId,
                            iterations,
                            saltB64,
                            hashB64,
                            recoverySaltBase64,
                            recoveryHashBase64,
                            failedAttempts,
                            lockoutUntil,
                            hardLocked,
                            recFailed,
                            recLockoutUntil,
                            recHardLocked,
                            updatedAt
                    )
            ));
        } catch (Exception ex) {
            LOGGER.warn("Could not read {}: {}", sourceLabel, ex.getMessage());
            return Optional.empty();
        }
    }

    private Optional<LockoutSidecar> readSidecarForRecord(String expectedRecordId) {
        if (!Files.isRegularFile(userLockoutPath) || expectedRecordId == null || expectedRecordId.isBlank()) {
            return Optional.empty();
        }
        try {
            String raw = Files.readString(userLockoutPath, StandardCharsets.UTF_8);
            JsonNode envelope = objectMapper.readTree(raw);
            String format = envelope.path("format").asString("");
            String cipherBase64 = envelope.path("data").asString("");
            if (!VAULT_FORMAT.equalsIgnoreCase(format) || cipherBase64.isBlank()) {
                return Optional.empty();
            }
            String payloadJson = protector.unprotectFromBase64(cipherBase64);
            JsonNode payload = objectMapper.readTree(payloadJson);
            if (!LOCKOUT_RECORD_TYPE.equals(payload.path("type").asString(""))) {
                return Optional.empty();
            }
            String sidecarRecordId = payload.path("recordId").asString("");
            if (!expectedRecordId.equals(sidecarRecordId)) {
                return Optional.empty();
            }
            return Optional.of(new LockoutSidecar(
                    sidecarRecordId,
                    Math.max(0, payload.path("failedAttempts").asInt(0)),
                    Math.max(0L, payload.path("lockoutUntilEpochSec").asLong(0L)),
                    payload.path("hardLocked").asBoolean(false),
                    Math.max(0, payload.path("recoveryFailedAttempts").asInt(0)),
                    Math.max(0L, payload.path("recoveryLockoutUntilEpochSec").asLong(0L)),
                    payload.path("recoveryHardLocked").asBoolean(false)
            ));
        } catch (Exception ex) {
            LOGGER.warn("Ignoring unreadable settings lockout sidecar: {}", ex.getMessage());
            return Optional.empty();
        }
    }

    private void deleteSidecarQuietly() {
        try {
            Files.deleteIfExists(userLockoutPath);
        } catch (IOException ignored) {
        }
    }

    private char[] generateFormattedRecoveryKey() {
        StringBuilder sb = new StringBuilder(RECOVERY_KEY_LENGTH + 4);
        for (int i = 0; i < RECOVERY_KEY_LENGTH; i++) {
            if (i > 0 && i % 5 == 0) {
                sb.append('-');
            }
            sb.append(RECOVERY_ALPHABET[secureRandom.nextInt(RECOVERY_ALPHABET.length)]);
        }
        char[] out = new char[sb.length()];
        sb.getChars(0, sb.length(), out, 0);
        return out;
    }

    public static char[] normalizeRecoveryKey(char[] rawKey) {
        if (rawKey == null || rawKey.length == 0) {
            return new char[0];
        }
        StringBuilder sb = new StringBuilder(rawKey.length);
        for (char ch : rawKey) {
            if (ch == '-' || Character.isWhitespace(ch)) {
                continue;
            }
            sb.append(Character.toUpperCase(ch));
        }
        char[] out = new char[sb.length()];
        sb.getChars(0, sb.length(), out, 0);
        return out;
    }

    private static long computePasswordCooldownSeconds(int failedAttempts) {
        if (failedAttempts >= TIER_3_FAILURES) {
            return TIER_3_LOCKOUT_SECONDS;
        }
        if (failedAttempts >= TIER_2_FAILURES) {
            return TIER_2_LOCKOUT_SECONDS;
        }
        if (failedAttempts >= TIER_1_FAILURES) {
            return TIER_1_LOCKOUT_SECONDS;
        }
        return 0L;
    }

    private static int nextCooldownThreshold(int failedAttempts) {
        if (failedAttempts < TIER_1_FAILURES) {
            return TIER_1_FAILURES;
        }
        return failedAttempts + 1;
    }

    private static String legacyRecordId(String saltBase64, String hashBase64) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest((saltBase64 + ":" + hashBase64).getBytes(StandardCharsets.UTF_8));
            return "legacy-" + Base64.getUrlEncoder().withoutPadding().encodeToString(Arrays.copyOf(digest, 12));
        } catch (Exception ex) {
            return "legacy-default";
        }
    }

    private static String emptyToNull(String value) {
        return (value == null || value.isBlank()) ? null : value;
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
            throw new IllegalStateException("Failed to write DPAPI settings password vault", ex);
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

    public record SettingsAuthStatus(
            boolean configured,
            boolean hasRecoveryKey,
            int failedAttempts,
            int remainingAttemptsBeforeCooldown,
            int remainingAttemptsBeforeHardLock,
            long remainingLockoutSeconds,
            boolean hardLocked,
            int recoveryFailedAttempts,
            int remainingRecoveryAttempts,
            long remainingRecoveryLockoutSeconds,
            boolean recoveryHardLocked
    ) {
    }

    private record LoadedFile(
            Path sourcePath,
            DpapiCredentialProtector.Scope sourceScope,
            StoredPasswordRecord record
    ) {
    }

    private record EffectiveAuthState(
            Path sourcePath,
            DpapiCredentialProtector.Scope sourceScope,
            StoredPasswordRecord record,
            boolean hasRecoveryKey,
            int failedAttempts,
            long lockoutUntilEpochSec,
            boolean hardLocked,
            int recoveryFailedAttempts,
            long recoveryLockoutUntilEpochSec,
            boolean recoveryHardLocked
    ) {
    }

    private record LockoutSidecar(
            String recordId,
            int failedAttempts,
            long lockoutUntilEpochSec,
            boolean hardLocked,
            int recoveryFailedAttempts,
            long recoveryLockoutUntilEpochSec,
            boolean recoveryHardLocked
    ) {
    }

    private record StoredPasswordRecord(
            int version,
            String recordId,
            int iterations,
            String saltBase64,
            String hashBase64,
            String recoverySaltBase64,
            String recoveryHashBase64,
            int failedAttempts,
            long lockoutUntilEpochSec,
            boolean hardLocked,
            int recoveryFailedAttempts,
            long recoveryLockoutUntilEpochSec,
            boolean recoveryHardLocked,
            long updatedAtEpochSec
    ) {
    }
}
