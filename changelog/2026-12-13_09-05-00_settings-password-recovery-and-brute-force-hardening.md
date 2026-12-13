# Changelog: Settings Password Recovery & Persistent Anti-Brute-Force Hardening

**Date:** `2026-12-13`  
**Component:** `client-agent`

## Summary
Added persisted escalating anti-brute-force lockout, Hard Lock, and in-app Master Recovery Key password reset to Settings UI authentication, aligned with `QueueManagement`.

## Changes
- **Auth Vault v2 (`SettingsPasswordVaultService`):**
  - Added `25`-character `XXXXX-XXXXX-XXXXX-XXXXX-XXXXX` Master Recovery Key (`PBKDF2WithHmacSHA256` salted hash) generated on setup, change, recovery reset, and automatic `v1 -> v2` upgrade.
  - Added persisted failure tracking, escalating cooldowns (`5->30s`, `8->120s`, `10->600s`), and permanent Hard Lock (`12` failures) in `settings-auth.dpapi` (plus `recordId`-bound `settings-lockout.dpapi` fallback for read-only `LocalMachine` folders), plus `5`-attempt recovery rate limiting.
- **Swing GUI (`MainFrame`, `SettingsUnlockDialog`, `SettingsPasswordDialog`, `RecoveryKeyDialog`, `SettingsResetPasswordDialog`):**
  - Replaced `MainFrame.verifyConfigPassword()` inline `JOptionPane` with dedicated `SettingsUnlockDialog` featuring live countdown timer, Hard Lock banner, and **فراموشی رمز عبور؟** recovery flow.
  - Added one-time `RecoveryKeyDialog` (copy / `.txt` export + confirmation) and `SettingsResetPasswordDialog`.
- **Scripts, Docs & Tests:**
  - Updated `deploy/set-agent-credentials.ps1` (v2 schema + Master Recovery Key output, `-SkipRecoveryKey`, `-ResetSettingsPassword` sidecar cleanup, `-Verify` status), `supporting-docs/agent-configuration-manual.md`, and `SettingsPasswordServiceTest`.
