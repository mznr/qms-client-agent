# Changelog — Protect `client-agent` Credentials with Windows DPAPI Vault

**Date:** 2026-12-09  
**Goal:** Eliminate plaintext `qms.auth.client-id` and `qms.auth.client-secret` storage from `config/application.yml` using Windows DPAPI encryption while keeping workstation setup and secret rotation effortless for branch users.

---

## Summary of Changes

### 1. Windows DPAPI Vault & Maven Packaging
- Added `net.java.dev.jna:jna-platform` (`5.19.1`, matching `hid4java`'s `jna:5.19.1`) in `pom.xml`.
- Excluded `*.dpapi` from `copy-config-to-jpackage-input` in `pom.xml` so workstation vaults are never bundled into installers.
- Added ProGuard keep rules for `AgentCredentialVaultService`, `DpapiCredentialProtector`, and `com.sun.jna.**` in `config/proguard/proguard-client-agent.pro`.
- Created `DpapiCredentialProtector.java` wrapping Win32 `CryptProtectData` / `CryptUnprotectData` (`Crypt32Util`) with application entropy (`Zafta.QMS.ClientAgent.CredentialVault.v1`) and both `CurrentUser` and `LocalMachine` scope support.
- Created `AgentCredentialVaultService.java` resolving encrypted `agent-credentials.dpapi` vaults with precedence:
  1. `%LOCALAPPDATA%\Zafta\client-agent\agent-credentials.dpapi` (`CurrentUser`)
  2. `config/agent-credentials.dpapi` / `app/config/agent-credentials.dpapi` (`LocalMachine`)
  3. Env vars (`QMS_AGENT_CLIENT_ID` / `QMS_AGENT_CLIENT_SECRET`)
- Removed hardcoded/default `client-id` and `client-secret` from `config/application.yml` (`""` fallback).

### 2. Live Runtime Rotation & Counter Settings GUI
- Exposed `ClientAgentApplication.getContext()`, added `@Autowired(required = false) setCredentialVaultService(...)` startup binding and live `reloadCredentials(clientId, clientSecret)` on `AgentTokenService` (clearing cached tokens and failure cooldowns for immediate re-authentication).
- Extended `ConfigDialog.java` and `ApplicationSettings.java` with `Client ID`, masked `Client Secret` (`JPasswordField`), green/amber DPAPI status indicator, secret preservation when blank, and non-admin credential saving to `%LOCALAPPDATA%` without requiring write access to `Program Files\...\config\application.yml`.
- Updated `MainFrame.java` Settings callback to hot-reload `AgentTokenService` cleanly without forcing an app restart when only credentials changed.

### 3. Provisioning Script & User Documentation
- Added `deploy/set-agent-credentials.ps1` using .NET `[System.Security.Cryptography.ProtectedData]` binary-compatible with JNA DPAPI, supporting masked prompts, `-Scope CurrentUser` / `-Scope LocalMachine`, and `-Verify`.
- Created simple user configuration manual [`supporting-docs/agent-configuration-manual.md`](../supporting-docs/agent-configuration-manual.md).
- Updated [`supporting-docs/deployment-manual.md`](../supporting-docs/deployment-manual.md) and synchronized `QueueManagement/supporting-docs/rbac-jwt-ssp-security-operations-guide.md` + `qms-ecosystem-knowledge.md`.
