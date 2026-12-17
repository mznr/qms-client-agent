# Changelog: Align PFX Password Prompting in Release Script

**Date:** 2026-12-13

## Changes
- **[deploy/build-signed-release.ps1](../deploy/build-signed-release.ps1)**
  - Moved the `Read-Host -AsSecureString` PFX password prompt outside the auto-discovery `else` block so passing `-PfxPath` without `-PfxPassword` or env vars always prompts cleanly when no Windows Certificate Store match is selected.
