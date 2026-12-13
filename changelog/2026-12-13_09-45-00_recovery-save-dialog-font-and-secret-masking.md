# Changelog: Recovery Save-Dialog Font Exemption & Client Secret Masking UX

**Date:** `2026-12-13`  
**Component:** `client-agent`

## Summary
Exempted the Recovery Key `.txt` save dialog from inheriting the global Persian font and aligned `ConfigDialog`'s `clientSecret` masking/reveal UX with `QueueManagement`.

## Changes
- Added `DialogUtils.showEnglishSaveFileDialog(...)` and `applyFontRecursively(...)` to temporarily use `SansSerif` (`12pt`) for `JFileChooser` and restore `UIManager` defaults cleanly in `finally`, wired into `RecoveryKeyDialog.saveToFile()`.
- Updated `ConfigDialog` to show `12`-character filled circles (`••••••••••••`) when `clientSecret` is already stored, clear on focus for rotation (restoring placeholder if left empty), preserve existing secrets when unedited, and add a **نمایش کلید امنیتی جدید** checkbox that reveals only newly typed characters.
- Updated `SettingsPasswordServiceTest` and `supporting-docs/agent-configuration-manual.md`.
