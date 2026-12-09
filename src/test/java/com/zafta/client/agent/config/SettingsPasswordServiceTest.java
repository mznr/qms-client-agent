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
}
