# Changelog — Protect Settings Password & All Runtime Config via Windows DPAPI Vaults

**Date:** 2026-12-09  
**Goal:** Eliminate the hardcoded Settings unlock password (`CONFIG_PASSWORD`) and plaintext YAML mutation (`YamlConfigService.save`) by securing both the Settings access password and all mutable counter/server/auth settings inside Windows DPAPI vaults.

---

## Summary of Changes

### 1. Hardened Settings Access Password (`SettingsPasswordPolicy` & `SettingsPasswordVaultService`)
- Removed `private static final String CONFIG_PASSWORD = "AryaZ@";` and date-suffix matching from `MainFrame.java` — zero hardcoded unlock secrets remain in source/bytecode.
- Added `SettingsPasswordPolicy.java` mirroring `QueueManagement`'s `PasswordPolicyValidator` complexity rules (`8–128` printable non-whitespace ASCII chars, uppercase + lowercase + digit + special, context identifier checks, no `4+` repeated or `5+` sequential runs or common weak cores).
- Added `SettingsPasswordVaultService.java` storing salted **PBKDF2-HMAC-SHA256** (`120,000` iterations, `16`-byte random salt) hashes encrypted inside an independent Windows DPAPI vault (`settings-auth.dpapi` in `%LOCALAPPDATA%\Zafta\client-agent\` with `config/` / `app/config/` fallback), verified via constant-time `MessageDigest.isEqual`.

### 2. Unified DPAPI Runtime Configuration & Immutable YAML Fallback
- Extended `AgentCredentialVaultService.java` (`agent-credentials.dpapi`) to also store `zafta.counter.id` and `qms.server.url` alongside `clientId` and `clientSecret` while retaining backwards compatibility when those fields are absent.
- Created `DpapiVaultEnvironmentLoader.java` and wired it into `ClientAgentApplication.main(...)` via `ApplicationListener<ApplicationEnvironmentPreparedEvent>` so `@FeignClient(url = "${qms.server.url}")` and `@Value("${zafta.counter.id}")` bind to DPAPI values before bean initialization.
- Made `YamlConfigService.java` strictly read-only fallback (`save(...)` removed); `ConfigDialog.java` saves all 4 settings directly into `%LOCALAPPDATA%\Zafta\client-agent\agent-credentials.dpapi` without needing Admin permissions to `Program Files`.
- Updated `config/proguard/proguard-client-agent.pro` with `-keep` rules for the new config & dialog classes.

### 3. GUI Workflow, PowerShell Tooling & Docs
- Added `SettingsPasswordDialog.java` (`SETUP` mode: new + confirm password; `CHANGE` mode: current + new + confirm password) and an adaptive button on `MainFrame.java` (`«تعیین رمز تنظیمات»` -> `«تغییر رمز تنظیمات»`), guiding first-time Settings access through password setup cleanly.
- Extended `deploy/set-agent-credentials.ps1` with `-CounterId`, `-ServerUrl`, `-SettingsPassword`, `-PromptSettingsPassword`, `-ResetSettingsPassword`, interactive `[1/2/3]` setup menu, UTF-8 PBKDF2-HMAC-SHA256 + DPAPI derivation, and `-Verify`.
- Updated [`supporting-docs/agent-configuration-manual.md`](../supporting-docs/agent-configuration-manual.md), [`supporting-docs/deployment-manual.md`](../supporting-docs/deployment-manual.md), and `QueueManagement` docs.
