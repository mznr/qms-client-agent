# Changelog: Install `client-agent` Under `C:\Program Files\Zafta\`

**Date:** 2026-12-13

## Changes
- **[deploy/harden-release.ps1](../deploy/harden-release.ps1)**
  - Added `"--install-dir", "Zafta\$AppName"` to `$stage2Args` so `jpackage` defaults to `C:\Program Files\Zafta\client-agent\`, matching `C:\Program Files\Zafta\Redis\` and `C:\Program Files\Zafta\QueueManagement\`.
