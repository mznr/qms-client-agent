# Changelog - Authenticode Code Signing Pipeline (`2026-12-08`)

## Summary
Implemented full-chain Authenticode & JAR code signing across `client-agent` counter workstation releases using the shared organization PKI (`Zafta QMS Root CA` -> `Zafta QMS Code Signing`), paired with runtime JAR signature + certificate pinning in `RuntimeIntegrityGuard`.

## Changes
- **Build & Packaging (`pom.xml`, `deploy/harden-release.ps1`, `deploy/build-signed-release.ps1`, `config/proguard/proguard-client-agent.pro`):**
  - Integrated automated JAR signing (`jarsigner`, `SHA256withRSA`, RFC 3161 timestamping with offline `-NoTimestamp` / `-Dcodesign.timestampUrl=` fallback, and strict PKIX verification), two-stage `jpackage` (`app-image` -> signed `client-agent.exe` launcher -> signed `client-agent-<version>.exe` installer), and fail-fast credential enforcement (with explicit `-Dcodesign.skip=true` escape hatch) into `-Phardened`.
  - Added `deploy/build-signed-release.ps1` wrapper and preserved `RuntimeIntegrityGuard` in `proguard-client-agent.pro`.
  - Staged unified trust artifacts under `target/dist/trust/` (`Zafta-QMS-Root-CA.crt`, `Zafta-QMS-Intermediate-CA.crt`, `Zafta-QMS-CodeSigning.cer`, Authenticode-signed `trust-shared-ca.ps1`) so each counter PC can trust both HTTPS (`qms-front`) and signed `client-agent` binaries/scripts in one step.
- **Runtime Verification (`src/main/java/com/zafta/client/agent/system/RuntimeIntegrityGuard.java`, `src/test/java/com/zafta/client/agent/system/RuntimeIntegrityGuardTest.java`):**
  - Added hardened JAR integrity verification (`JarFile(path, true)` + pinned SHA-256 fingerprint validation against `META-INF/zafta-codesign.properties` and Spring Boot 4.2 `nested:` `/!` URL handling) before Spring/Swing initialization.
  - Added unit tests and verified live tampered vs signed JAR bootstrap behavior (`10/10` suite tests passing).
- **Documentation (`supporting-docs/hardened-build-and-release-manual.md`):**
  - Updated counter workstation build, signing, `trust-shared-ca.ps1`, `certutil.exe`, and AD GPO deployment instructions.
