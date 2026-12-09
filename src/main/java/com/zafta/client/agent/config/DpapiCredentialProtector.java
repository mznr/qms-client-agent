package com.zafta.client.agent.config;

import com.sun.jna.Platform;
import com.sun.jna.platform.win32.Crypt32Util;
import com.sun.jna.platform.win32.WinCrypt;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Objects;

/**
 * Windows DPAPI (Crypt32.dll) wrapper used to encrypt and decrypt sensitive
 * client-agent credentials at rest with an application-specific entropy.
 */
public class DpapiCredentialProtector {

    public static final String ENTROPY_TEXT = "Zafta.QMS.ClientAgent.CredentialVault.v1";
    private static final byte[] APP_ENTROPY = ENTROPY_TEXT.getBytes(StandardCharsets.UTF_8);
    private static final String BLOB_DESCRIPTION = "Zafta QMS Client-Agent Credentials";

    public enum Scope {
        CURRENT_USER(0, "CurrentUser"),
        LOCAL_MACHINE(WinCrypt.CRYPTPROTECT_LOCAL_MACHINE, "LocalMachine");

        private final int flags;
        private final String label;

        Scope(int flags, String label) {
            this.flags = flags;
            this.label = label;
        }

        public int getFlags() {
            return flags;
        }

        public String getLabel() {
            return label;
        }
    }

    public boolean isSupportedOs() {
        return Platform.isWindows();
    }

    public byte[] protect(byte[] plaintext, Scope scope) {
        Objects.requireNonNull(plaintext, "plaintext must not be null");
        Scope effectiveScope = scope == null ? Scope.CURRENT_USER : scope;
        ensureWindows();
        try {
            return Crypt32Util.cryptProtectData(
                    plaintext,
                    APP_ENTROPY,
                    effectiveScope.getFlags(),
                    BLOB_DESCRIPTION,
                    null
            );
        } catch (RuntimeException ex) {
            throw new IllegalStateException("Windows DPAPI encryption failed (" + effectiveScope.getLabel() + "): " + ex.getMessage(), ex);
        }
    }

    public byte[] unprotect(byte[] protectedBytes) {
        Objects.requireNonNull(protectedBytes, "protectedBytes must not be null");
        ensureWindows();
        try {
            return Crypt32Util.cryptUnprotectData(
                    protectedBytes,
                    APP_ENTROPY,
                    0,
                    null
            );
        } catch (RuntimeException ex) {
            throw new IllegalStateException("Windows DPAPI decryption failed: " + ex.getMessage(), ex);
        }
    }

    public String protectToBase64(String plaintextUtf8, Scope scope) {
        Objects.requireNonNull(plaintextUtf8, "plaintextUtf8 must not be null");
        byte[] encrypted = protect(plaintextUtf8.getBytes(StandardCharsets.UTF_8), scope);
        return Base64.getEncoder().encodeToString(encrypted);
    }

    public String unprotectFromBase64(String protectedBase64) {
        if (protectedBase64 == null || protectedBase64.isBlank()) {
            throw new IllegalArgumentException("Encrypted DPAPI payload must not be blank");
        }
        byte[] decoded = Base64.getDecoder().decode(protectedBase64.trim());
        byte[] plaintext = unprotect(decoded);
        return new String(plaintext, StandardCharsets.UTF_8);
    }

    private void ensureWindows() {
        if (!isSupportedOs()) {
            throw new IllegalStateException("Windows DPAPI credential vault is only supported on Windows hosts");
        }
    }
}
