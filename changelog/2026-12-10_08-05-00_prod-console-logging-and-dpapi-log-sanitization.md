# Changelog — Simplified Production Console Logging & Sanitized DPAPI Logs

**Date:** 2026-12-10  
**Goal:** Align `client-agent` console logging with `QueueManagement`'s `prod` logback pattern (`%d{HH:mm:ss} %msg%n%nopex`) and remove full `.dpapi` OS file paths from vault logs.

---

## Summary of Changes
- **Logback Configuration (`config/logback-spring*.xml` & `pom.xml`):**
  - Added `config/logback-spring.xml`, `config/logback-spring-prod.xml`, and `config/logback-spring-dev.xml`.
  - Default and `prod` profiles format console output cleanly as `%d{HH:mm:ss} %msg%n%nopex` while writing detailed rolling logs to `logs/application.log` and `logs/error.log`. `dev` profile retains full console logger details.
  - Included the three Logback XML files inside `pom.xml` `<resources>`.
- **Sanitized DPAPI Vault Logs:**
  - Updated `AgentCredentialVaultService.java` and `SettingsPasswordVaultService.java` to omit full filesystem paths from log messages, logging concise status messages (`"Saved DPAPI configuration ({}) successfully"`, `"Saved DPAPI settings password ({}) successfully"`).
