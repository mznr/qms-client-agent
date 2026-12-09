# Changelog — Remove `qms.server.url`, `qms.auth`, & `zafta.counter.id` from `application.yml`

**Date:** 2026-12-09  
**Goal:** Remove `zafta.counter.id`, `qms.server.url`, and `qms.auth.*` blocks completely from `config/application.yml` and clean up `FallbackYamlConfigReader`.

---

## Summary of Changes
- Removed `zafta.counter.id` and the entire `qms:` block (`server.url`, `auth.*`) from `config/application.yml`, leaving only read-only server port (`6601`), HID display IDs, and `info.app` metadata.
- Deleted `FallbackYamlConfigReader.java` and `FallbackYamlConfigReaderTest.java` (and removed its references from `AgentRuntimeSettingsService.java`, `ConfigDialog.java`, `MainFrame.java`, `AgentCredentialVaultServiceTest.java`, and `config/proguard/proguard-client-agent.pro`). `AgentRuntimeSettingsService` resolves DPAPI vault -> optional env/Spring overrides -> built-in defaults (`counterId=1`, `serverUrl=http://localhost:6600`).
- Updated `MainFrame.java` missing-credentials tooltip cleanly (`"اعتبارنامه کلاینت باجه در تنظیمات (DPAPI) تعریف نشده است"`) and synced manuals & `QueueManagement` docs.
