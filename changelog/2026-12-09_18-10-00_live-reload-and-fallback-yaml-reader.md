# Changelog — Zero-Restart Live Reload, `@Value` Removal & `FallbackYamlConfigReader`

**Date:** 2026-12-09  
**Goal:** Replace `YamlConfigService` (and its unused `configFileOverride` field) with stateless `FallbackYamlConfigReader`, remove `@Value` startup bindings for `counterId`/`serverUrl` in favor of unified `AgentRuntimeSettingsService`, and enable live hot-reload for all 4 Settings fields without restarting the app.

---

## Summary of Changes

### 1. Stateless `FallbackYamlConfigReader` & Unified `AgentRuntimeSettingsService`
- Replaced `YamlConfigService` (removing `File configFileOverride` and its 1-arg test constructor) with stateless `FallbackYamlConfigReader.java` (`load()` only).
- Added `AgentRuntimeSettingsService.java` as single runtime source of truth (DPAPI vault -> env/Spring fallback -> `FallbackYamlConfigReader` defaults), removing `DpapiVaultEnvironmentLoader.java` and simplifying `ClientAgentApplication.java` back to `SpringApplication.run(...)`.
- Updated `config/proguard/proguard-client-agent.pro` to keep `AgentRuntimeSettingsService` and `FallbackYamlConfigReader`.

### 2. Zero-Restart Hot-Reload Across Services & OpenFeign
- Removed `@Value("${zafta.counter.id}")` from `QMSAgentService` & `CounterHIDDisplayService`, and `@Value("${qms.server.url:http://localhost:6600}")` from `AgentTokenService`.
- Updated `AgentTokenService` with `volatile serverBaseUrl` + `reloadConfiguration(newServerUrl, clientId, clientSecret)` and wired dynamic `RequestTemplate.target(...)` rewriting in `FeignConfig` (preserving `/api/v1`) alongside a safe bootstrap placeholder on `QMSClient`.
- Added `reloadRuntimeConfiguration(int newCounterId, boolean resetConnectivityState)` on `QMSAgentService` (triggering immediate async heartbeat) and `updateCounterId(int)` on `CounterHIDDisplayService`.
- Refactored `ConfigDialog.java`, `ApplicationSettings.java`, and `MainFrame.java` to apply all 4 settings live and remove the restart-required modal prompt.

### 3. Tests & Documentation
- Replaced `YamlConfigServiceTest` with `FallbackYamlConfigReaderTest`, refined `AgentAuthAndFeignInterceptorTest` (adding dynamic Feign URL target rewriting check), updated `AgentCredentialVaultServiceTest` for `AgentRuntimeSettingsService`, and added `reloadRuntimeConfiguration` heartbeat verification in `QMSAgentConnectionStatusTest`.
- Updated [`supporting-docs/agent-configuration-manual.md`](../supporting-docs/agent-configuration-manual.md) and `QueueManagement` docs to reflect zero-restart Settings apply.
