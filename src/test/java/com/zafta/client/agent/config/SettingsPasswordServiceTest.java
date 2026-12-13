package com.zafta.client.agent.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SettingsPasswordServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void enforcesQmsPasswordComplexityRules() {
        assertThat(SettingsPasswordPolicy.validate("Zafta#2026Qx", "agent_counter_1")).isEmpty();

        assertThat(SettingsPasswordPolicy.validate("Short1!", null)).isNotEmpty();
        assertThat(SettingsPasswordPolicy.validate("nouppercase1!", null)).isNotEmpty();
        assertThat(SettingsPasswordPolicy.validate("NOLOWERCASE1!", null)).isNotEmpty();
        assertThat(SettingsPasswordPolicy.validate("NoDigitHere!!", null)).isNotEmpty();
        assertThat(SettingsPasswordPolicy.validate("NoSpecial1234", null)).isNotEmpty();
        assertThat(SettingsPasswordPolicy.validate("Has Space1!a", null)).isNotEmpty();
        assertThat(SettingsPasswordPolicy.validate("Aaaa#12345z", null)).isNotEmpty();
        assertThat(SettingsPasswordPolicy.validate("Abcde#9871x", null)).isNotEmpty();
        assertThat(SettingsPasswordPolicy.validate("Qwerty#9871x", null)).isNotEmpty();
        assertThat(SettingsPasswordPolicy.validate("Passw0rd#99x", null)).isNotEmpty();
        assertThat(SettingsPasswordPolicy.validate("agent_counter_1!A", "agent_counter_1")).isNotEmpty();
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void setsVerifiesAndChangesSettingsPasswordInsideDpapiVault() throws Exception {
        Path userVault = tempDir.resolve("user").resolve("settings-auth.dpapi");
        Path machineVault = tempDir.resolve("machine").resolve("settings-auth.dpapi");

        SettingsPasswordVaultService service = new SettingsPasswordVaultService(
                new DpapiCredentialProtector(),
                userVault,
                List.of(machineVault)
        );

        assertThat(service.isPasswordConfigured()).isFalse();

        char[] pw1 = "ZaftaBranch#92X".toCharArray();
        char[] badConfirm = "ZaftaBranch#93Y".toCharArray();
        assertThatThrownBy(() -> service.setInitialPassword(pw1, badConfirm, "agent_1"))
                .isInstanceOf(IllegalArgumentException.class);

        service.setInitialPassword(pw1, pw1.clone(), "agent_1");
        assertThat(service.isPasswordConfigured()).isTrue();
        assertThat(Files.readString(userVault, StandardCharsets.UTF_8))
                .contains("\"format\" : \"DPAPI\"")
                .doesNotContain("ZaftaBranch#92X");

        assertThat(service.verifyPassword("ZaftaBranch#92X".toCharArray())).isTrue();
        assertThat(service.verifyPassword("ZaftaBranch#92X2026-12-09".toCharArray())).isFalse();
        assertThat(service.verifyPassword("WrongPass#92X".toCharArray())).isFalse();

        // Cannot bypass current password using setInitialPassword once set
        assertThatThrownBy(() -> service.setInitialPassword(pw1, pw1.clone(), null))
                .isInstanceOf(IllegalStateException.class);

        // Wrong current password rejected on changePassword
        assertThatThrownBy(() -> service.changePassword(
                "WrongPass#92X".toCharArray(),
                "NewZafta#88Km".toCharArray(),
                "NewZafta#88Km".toCharArray(),
                null
        )).isInstanceOf(IllegalArgumentException.class);

        // Change succeeds cleanly
        service.changePassword(
                "ZaftaBranch#92X".toCharArray(),
                "NewZafta#88Km".toCharArray(),
                "NewZafta#88Km".toCharArray(),
                null
        );
        assertThat(service.verifyPassword("ZaftaBranch#92X".toCharArray())).isFalse();
        assertThat(service.verifyPassword("NewZafta#88Km".toCharArray())).isTrue();
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void powershellScriptCreatesAndResetsPbkdf2DpapiSettingsPasswordCompatibleWithJava() throws Exception {
        Path scriptPath = Path.of("deploy", "set-agent-credentials.ps1").toAbsolutePath();
        Path settingsVault = tempDir.resolve("ps-settings").resolve("settings-auth.dpapi");
        String rawPw = "BranchOps!77Qx";

        ProcessBuilder createPb = new ProcessBuilder(
                "powershell.exe",
                "-NoProfile",
                "-ExecutionPolicy", "Bypass",
                "-File", scriptPath.toString(),
                "-SettingsPassword", rawPw,
                "-Scope", "CurrentUser",
                "-TargetPath", settingsVault.toString(),
                "-Verify"
        );
        createPb.redirectErrorStream(true);
        Process p1 = createPb.start();
        String out1 = new String(p1.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertThat(p1.waitFor(20, TimeUnit.SECONDS)).isTrue();
        assertThat(p1.exitValue()).withFailMessage("PS settings pw script failed: %s", out1).isZero();
        assertThat(out1).contains("DPAPI + PBKDF2-HMAC-SHA256 verified");

        // Verify Java verifies the exact PowerShell-created PBKDF2-HMAC-SHA256 + DPAPI hash
        SettingsPasswordVaultService service = new SettingsPasswordVaultService(
                new DpapiCredentialProtector(),
                settingsVault,
                List.of()
        );
        assertThat(service.isPasswordConfigured()).isTrue();
        assertThat(service.verifyPassword(rawPw.toCharArray())).isTrue();
        assertThat(service.verifyPassword("WrongPw!77Qx".toCharArray())).isFalse();

        // Reset deletes settings-auth.dpapi cleanly
        ProcessBuilder resetPb = new ProcessBuilder(
                "powershell.exe",
                "-NoProfile",
                "-ExecutionPolicy", "Bypass",
                "-File", scriptPath.toString(),
                "-ResetSettingsPassword",
                "-TargetPath", settingsVault.toString()
        );
        resetPb.redirectErrorStream(true);
        Process p2 = resetPb.start();
        assertThat(p2.waitFor(20, TimeUnit.SECONDS)).isTrue();
        assertThat(p2.exitValue()).isZero();
        assertThat(Files.exists(settingsVault)).isFalse();
        assertThat(service.isPasswordConfigured()).isFalse();
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void persistedEscalatingLockoutHardLockAndRecoveryKeyWorkAcrossRestarts() {
        Path userVault = tempDir.resolve("lockout").resolve("settings-auth.dpapi");
        java.util.concurrent.atomic.AtomicLong clock = new java.util.concurrent.atomic.AtomicLong(1_700_000_000L);
        SettingsPasswordVaultService service = new SettingsPasswordVaultService(
                new DpapiCredentialProtector(),
                userVault,
                List.of(),
                clock::get
        );

        char[] recKey = service.setInitialPassword("ZaftaBranch#92X".toCharArray(), "ZaftaBranch#92X".toCharArray(), "agent_1");
        assertThat(recKey).isNotNull();
        assertThat(new String(recKey)).matches("^[23456789ABCDEFGHJKLMNPQRSTUVWXYZ]{5}(-[23456789ABCDEFGHJKLMNPQRSTUVWXYZ]{5}){4}$");

        for (int i = 0; i < 5; i++) {
            assertThat(service.verifyPassword("WrongPass#92X".toCharArray())).isFalse();
        }
        assertThat(service.getAuthStatus().remainingLockoutSeconds()).isEqualTo(30L);

        // Simulated restart preserves lockout
        SettingsPasswordVaultService restarted = new SettingsPasswordVaultService(
                new DpapiCredentialProtector(),
                userVault,
                List.of(),
                clock::get
        );
        assertThat(restarted.getAuthStatus().failedAttempts()).isEqualTo(5);
        assertThat(restarted.verifyPassword("ZaftaBranch#92X".toCharArray())).isFalse();

        for (int attempt = 6; attempt <= 8; attempt++) {
            clock.addAndGet(31L);
            assertThat(restarted.verifyPassword("WrongPass#92X".toCharArray())).isFalse();
        }
        assertThat(restarted.getAuthStatus().remainingLockoutSeconds()).isEqualTo(120L);

        for (int attempt = 9; attempt <= 10; attempt++) {
            clock.addAndGet(121L);
            assertThat(restarted.verifyPassword("WrongPass#92X".toCharArray())).isFalse();
        }
        assertThat(restarted.getAuthStatus().remainingLockoutSeconds()).isEqualTo(600L);

        clock.addAndGet(601L);
        assertThat(restarted.verifyPassword("WrongPass#92X".toCharArray())).isFalse();
        clock.addAndGet(601L);
        assertThat(restarted.verifyPassword("WrongPass#92X".toCharArray())).isFalse();
        assertThat(restarted.getAuthStatus().hardLocked()).isTrue();
        assertThat(restarted.verifyPassword("ZaftaBranch#92X".toCharArray())).isFalse();

        String formattedLower = new String(recKey).replace("-", "").toLowerCase(java.util.Locale.ROOT);
        char[] rotatedRecKey = restarted.resetPasswordWithRecoveryKey(
                formattedLower.toCharArray(),
                "Recovered#88Km".toCharArray(),
                "Recovered#88Km".toCharArray(),
                "agent_1"
        );
        assertThat(rotatedRecKey).isNotNull();
        assertThat(new String(rotatedRecKey)).isNotEqualTo(new String(recKey));
        assertThat(restarted.getAuthStatus().hardLocked()).isFalse();
        assertThat(restarted.verifyPassword("Recovered#88Km".toCharArray())).isTrue();

        for (int i = 0; i < 5; i++) {
            if (i >= 3) {
                clock.addAndGet(61L);
            }
            assertThatThrownBy(() -> restarted.resetPasswordWithRecoveryKey(
                    recKey,
                    "Another#99Km".toCharArray(),
                    "Another#99Km".toCharArray(),
                    "agent_1"
            )).isInstanceOf(RuntimeException.class);
        }
        assertThat(restarted.getAuthStatus().recoveryHardLocked()).isTrue();
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void configDialogMasksStoredSecretShowsRevealOnlyForNewInputAndFileChooserUsesEnglishFont() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless(), "Swing test requires display");

        Path credVault = tempDir.resolve("config-ui").resolve("agent-credentials.dpapi");
        AgentCredentialVaultService vaultService = new AgentCredentialVaultService(
                new DpapiCredentialProtector(),
                credVault,
                List.of()
        );
        vaultService.saveUserSettings("2", "http://localhost:6600", "agent_2", "StoredSecret!99", null);

        javax.swing.SwingUtilities.invokeAndWait(() -> {
            com.zafta.client.agent.ui.dialogs.ConfigDialog dialog =
                    new com.zafta.client.agent.ui.dialogs.ConfigDialog(null, vaultService, null);
            try {
                javax.swing.JPasswordField secretField = findFirst(dialog.getContentPane(), javax.swing.JPasswordField.class);
                javax.swing.JCheckBox revealBox = findFirst(dialog.getContentPane(), javax.swing.JCheckBox.class);
                assertThat(secretField).isNotNull();
                assertThat(revealBox).isNotNull();

                // Stored secret shows 12-dot placeholder and NEVER reveals when checkbox is toggled
                assertThat(secretField.getPassword()).hasSize(12);
                revealBox.doClick();
                assertThat(secretField.getEchoChar()).isNotEqualTo((char) 0);

                // Typing a new secret allows revealBox to unmask ONLY the newly typed secret
                secretField.setText("NewTypedSecret#1");
                assertThat(secretField.getEchoChar()).isEqualTo((char) 0);
            } finally {
                dialog.dispose();
            }

            javax.swing.JFileChooser chooser = new javax.swing.JFileChooser();
            com.zafta.client.agent.ui.dialogs.DialogUtils.applyFontRecursively(
                    chooser,
                    com.zafta.client.agent.ui.AppFonts.ENGLISH
            );
            assertThat(chooser.getFont().getFamily()).isNotEqualToIgnoringCase("B Nazanin");
            assertThat(chooser.getFont().canDisplayUpTo("C:\\Users\\Desktop\\zafta-client-agent-recovery-key.txt")).isEqualTo(-1);
        });
    }

    private static <T extends java.awt.Component> T findFirst(java.awt.Container root, Class<T> type) {
        for (java.awt.Component child : root.getComponents()) {
            if (type.isInstance(child)) {
                return type.cast(child);
            }
            if (child instanceof java.awt.Container nested) {
                T found = findFirst(nested, type);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}
