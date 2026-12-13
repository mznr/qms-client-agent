# Changelog: Fix Installed `.exe` Boot Crash & `Program Files` Runtime Paths

**Date:** `2026-12-13`  
**Component:** `client-agent`

## Summary
Resolved the immediate JVM boot-layer crash on installed `.exe` launches (`Module jdk.management.agent not found`) and relocated writable runtime lock/log paths out of read-only `C:\Program Files\`.

## Changes
- Removed `--java-options -Dcom.sun.management.jmxremote=false` from `deploy/harden-release.ps1` and added a `.cfg` verification check in `Assert-HardenedIntegrity`.
- Updated `SingleInstanceLock` to store `app.lock` under `%LOCALAPPDATA%\Zafta\client-agent\app.lock` and added automatic `LOG_PATH` fallback to `%LOCALAPPDATA%\Zafta\client-agent\logs` in `MyGuiApp` and `ClientAgentApplication` when the working directory is read-only.
- Added unit tests in `RuntimeIntegrityGuardTest`.
