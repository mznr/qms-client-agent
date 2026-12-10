# Changelog — Build Version from `pom.xml` & Counter ID / Version on GUI

**Date:** 2026-12-10  
**Goal:** Eliminate `info.app` version drift in `config/application.yml` by reading the `pom.xml` build version via `META-INF/build-info.properties`, and display both the active Counter ID (`باجه <id>`) and App Version (`V <version>`) on `MainFrame`.

---

## Summary of Changes
- **Added `AppMetadata.java`:** Hardcodes `APP_NAME` (`"QMS Client Agent"`) and `APP_DESCRIPTION` (`"Zafta QMS Client"`), and loads `getAppVersion()` from `/META-INF/build-info.properties` (`build.version` generated from `pom.xml`), matching `QueueManagement`'s `MyGuiApp.getAppVersion()`.
- **Removed `info.app` from `config/application.yml` & `@Value("${info.app.version}")` from `QMSAgentService.java`:** Replaced with `AppMetadata.getAppVersion()`.
- **Updated `MainFrame.java`:**
  - Added live `باجه <id>` indicator (`counterStatusLabel`) in the status row, updated automatically when `ConfigDialog` saves a new Counter ID.
  - Added `V <version>` label (`Consolas`, `11pt`, `Color.GRAY`) at the bottom-left (`BorderLayout.WEST`) of the footer bar, matching `QueueManagement`.
- **Tests & Docs:** Added `AppMetadataTest.java`, updated `supporting-docs/deployment-manual.md`, and verified `.\mvnw.cmd test`.
