package com.zafta.client.agent.config;

import com.zafta.client.agent.services.AgentTokenService;
import com.zafta.client.agent.ui.AppNotifier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.env.MockEnvironment;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentCredentialVaultServiceTest {

    @TempDir
    Path tempDir;

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void dpapiRoundTripStoresAllFourSettingsAndOverridesEnvironmentBeforeBeanBinding() throws Exception {
        DpapiCredentialProtector protector = new DpapiCredentialProtector();
        Path userVault = tempDir.resolve("user").resolve("agent-credentials.dpapi");
        Path machineVault = tempDir.resolve("machine").resolve("agent-credentials.dpapi");

        AgentCredentialVaultService service = new AgentCredentialVaultService(
                protector,
                userVault,
                List.of(machineVault)
        );

        String secret = "SuperSecret-Rotate-2026!";
        service.saveUserSettings("7", "http://10.20.30.40:6600", "agent_counter_7", secret, null);

        String rawVault = Files.readString(userVault, StandardCharsets.UTF_8);
        assertThat(rawVault).contains("\"format\" : \"DPAPI\"");
        assertThat(rawVault).doesNotContain(secret);
        assertThat(rawVault).doesNotContain("agent_counter_7");
        assertThat(rawVault).doesNotContain("10.20.30.40");

        Optional<AgentCredentialVaultService.LoadedCredentials> loaded = service.loadCredentials();
        assertThat(loaded).isPresent();
        assertThat(loaded.get().counterId()).isEqualTo("7");
        assertThat(loaded.get().serverUrl()).isEqualTo("http://10.20.30.40:6600");
        assertThat(loaded.get().clientId()).isEqualTo("agent_counter_7");
        assertThat(loaded.get().clientSecret()).isEqualTo(secret);
        assertThat(loaded.get().scope()).isEqualTo(DpapiCredentialProtector.Scope.CURRENT_USER);

        // Verify AgentRuntimeSettingsService resolves DPAPI > Environment > FallbackYamlConfigReader cleanly
        MockEnvironment env = new MockEnvironment()
                .withProperty("zafta.counter.id", "99")
                .withProperty("qms.server.url", "http://fallback-env:6600");
        QmsAuthProperties authProperties = new QmsAuthProperties();
        AgentRuntimeSettingsService runtimeSettings = new AgentRuntimeSettingsService(
                service,
                new FallbackYamlConfigReader(),
                authProperties,
                env
        );

        assertThat(runtimeSettings.getCounterId()).isEqualTo(7);
        assertThat(runtimeSettings.getServerUrl()).isEqualTo("http://10.20.30.40:6600");
        assertThat(authProperties.getClientId()).isEqualTo("agent_counter_7");
        assertThat(authProperties.getClientSecret()).isEqualTo(secret);

        runtimeSettings.applyRuntimeUpdate(12, "http://10.20.30.55:6600", "agent_counter_12", "rotated-live-secret");
        assertThat(runtimeSettings.getCounterId()).isEqualTo(12);
        assertThat(runtimeSettings.getServerUrl()).isEqualTo("http://10.20.30.55:6600");
        assertThat(authProperties.getClientId()).isEqualTo("agent_counter_12");
        assertThat(authProperties.getClientSecret()).isEqualTo("rotated-live-secret");

        // LocalMachine scope test
        Path lmVault = tempDir.resolve("lm").resolve("agent-credentials.dpapi");
        AgentCredentialVaultService lmService = new AgentCredentialVaultService(
                protector,
                tempDir.resolve("missing-user.dpapi"),
                List.of(lmVault)
        );
        lmService.saveCredentialsToPath(
                "9",
                "http://192.168.5.10:6600",
                "agent_counter_9",
                "MachineSecret!99",
                lmVault,
                DpapiCredentialProtector.Scope.LOCAL_MACHINE
        );
        Optional<AgentCredentialVaultService.LoadedCredentials> lmLoaded = lmService.loadCredentials();
        assertThat(lmLoaded).isPresent();
        assertThat(lmLoaded.get().counterId()).isEqualTo("9");
        assertThat(lmLoaded.get().serverUrl()).isEqualTo("http://192.168.5.10:6600");
        assertThat(lmLoaded.get().clientId()).isEqualTo("agent_counter_9");
        assertThat(lmLoaded.get().clientSecret()).isEqualTo("MachineSecret!99");
        assertThat(lmLoaded.get().scope()).isEqualTo(DpapiCredentialProtector.Scope.LOCAL_MACHINE);
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void resolvesUserVaultBeforeMachineVaultAndPreservesExistingSecretOnBlankInput() {
        DpapiCredentialProtector protector = new DpapiCredentialProtector();
        Path userVault = tempDir.resolve("localappdata").resolve("agent-credentials.dpapi");
        Path machineVault = tempDir.resolve("programfiles-config").resolve("agent-credentials.dpapi");

        AgentCredentialVaultService service = new AgentCredentialVaultService(
                protector,
                userVault,
                List.of(machineVault)
        );

        service.saveCredentialsToPath(
                "2",
                "http://192.168.10.2:6600",
                "machine_client",
                "machine_secret",
                machineVault,
                DpapiCredentialProtector.Scope.LOCAL_MACHINE
        );

        assertThat(service.loadCredentials())
                .isPresent()
                .get()
                .satisfies(creds -> {
                    assertThat(creds.counterId()).isEqualTo("2");
                    assertThat(creds.clientId()).isEqualTo("machine_client");
                    assertThat(creds.clientSecret()).isEqualTo("machine_secret");
                });

        // Update counterId/serverUrl/clientId while leaving secret blank -> promotes to user vault keeping existing secret
        AgentCredentialVaultService.LoadedCredentials preserved =
                service.saveUserSettings("4", "http://192.168.10.50:6600", "rotated_client_id", "", null);
        assertThat(preserved.counterId()).isEqualTo("4");
        assertThat(preserved.serverUrl()).isEqualTo("http://192.168.10.50:6600");
        assertThat(preserved.clientId()).isEqualTo("rotated_client_id");
        assertThat(preserved.clientSecret()).isEqualTo("machine_secret");

        // Rotate secret explicitly
        service.saveUserSettings("4", "http://192.168.10.50:6600", "rotated_client_id", "brand_new_secret", null);
        assertThat(service.loadCredentials())
                .isPresent()
                .get()
                .extracting(AgentCredentialVaultService.LoadedCredentials::clientSecret)
                .isEqualTo("brand_new_secret");

        // Error if clientId supplied with blank secret when no prior secret exists
        AgentCredentialVaultService emptyService = new AgentCredentialVaultService(
                protector,
                tempDir.resolve("empty-user.dpapi"),
                List.of(tempDir.resolve("empty-machine.dpapi"))
        );
        assertThatThrownBy(() -> emptyService.saveUserCredentialsPreservingSecret("new_id", "", null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void powershellScriptAndJavaDpapiVaultAreBinaryInteroperable() throws Exception {
        Path scriptPath = Path.of("deploy", "set-agent-credentials.ps1").toAbsolutePath();
        assertThat(Files.isRegularFile(scriptPath)).isTrue();

        Path psOutVault = tempDir.resolve("ps-generated").resolve("agent-credentials.dpapi");
        String psCounterId = "8";
        String psServerUrl = "http://10.0.0.88:6600";
        String psClientId = "agent_ps_interop";
        String psSecret = "PsSecret!@#2026_Zafta";

        ProcessBuilder pb = new ProcessBuilder(
                "powershell.exe",
                "-NoProfile",
                "-ExecutionPolicy", "Bypass",
                "-File", scriptPath.toString(),
                "-CounterId", psCounterId,
                "-ServerUrl", psServerUrl,
                "-ClientId", psClientId,
                "-ClientSecret", psSecret,
                "-Scope", "CurrentUser",
                "-TargetPath", psOutVault.toString(),
                "-Verify"
        );
        pb.redirectErrorStream(true);
        Process process = pb.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean finished = process.waitFor(20, TimeUnit.SECONDS);
        assertThat(finished).isTrue();
        assertThat(process.exitValue()).withFailMessage("PS script failed: %s", output).isZero();
        assertThat(output).contains("Verify    : OK");

        AgentCredentialVaultService service = new AgentCredentialVaultService(
                new DpapiCredentialProtector(),
                psOutVault,
                List.of()
        );
        Optional<AgentCredentialVaultService.LoadedCredentials> loaded = service.loadCredentials();
        assertThat(loaded).isPresent();
        assertThat(loaded.get().counterId()).isEqualTo(psCounterId);
        assertThat(loaded.get().serverUrl()).isEqualTo(psServerUrl);
        assertThat(loaded.get().clientId()).isEqualTo(psClientId);
        assertThat(loaded.get().clientSecret()).isEqualTo(psSecret);
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void agentTokenServiceLoadsFromVaultAndClearsCooldownOnLiveReload() {
        Path userVault = tempDir.resolve("token-test").resolve("agent-credentials.dpapi");
        AgentCredentialVaultService vaultService = new AgentCredentialVaultService(
                new DpapiCredentialProtector(),
                userVault,
                List.of()
        );
        vaultService.saveUserCredentials("counter_agent_5", "vault-secret-5");

        QmsAuthProperties props = new QmsAuthProperties();
        props.setFailureCooldownSeconds(60);

        AgentTokenService tokenService = new AgentTokenService(props, "http://127.0.0.1:65535");
        assertThat(tokenService.getValidAccessToken()).isNull();
        assertThat(tokenService.getAuthStatus()).isEqualTo(AppNotifier.AuthStatus.MISSING_CREDENTIALS);
        assertThat(tokenService.isInAuthFailureCooldown()).isTrue();

        tokenService.setCredentialVaultService(vaultService);
        assertThat(props.getClientId()).isEqualTo("counter_agent_5");
        assertThat(props.getClientSecret()).isEqualTo("vault-secret-5");

        tokenService.reloadCredentials("counter_agent_5_rotated", "new-rotated-secret");
        assertThat(props.getClientId()).isEqualTo("counter_agent_5_rotated");
        assertThat(props.getClientSecret()).isEqualTo("new-rotated-secret");
        assertThat(tokenService.getAuthStatus()).isEqualTo(AppNotifier.AuthStatus.UNINITIALIZED);
        assertThat(tokenService.isInAuthFailureCooldown()).isFalse();
    }
}
