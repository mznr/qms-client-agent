# Changelog: Multi-Layer Anti-Reverse-Engineering Hardening (`client-agent`)

- **Date:** 2026-12-03
- **Branch:** `refactor/security`
- **Scope:** `client-agent` Maven build pipeline, compiler debug stripping, ProGuard bytecode obfuscation, stripped `jlink` JRE, `jpackage` anti-attach options, runtime debugger/agent guard, release verification, and build documentation.

## Summary of Changes
1. **Layer 1 — Packaging & Installer Hygiene:**
   - Excluded `config/proguard/**` rules from `copy-config-to-jpackage-input` in `pom.xml`.
2. **Layer 2 & 3 — Compiler Debug Stripping & ProGuard Obfuscation:**
   - Configured `maven-compiler-plugin` with `<parameters>true</parameters>`, and added `-Phardened` (`<debug>false</debug>` for `javac -g:none`).
   - Added `config/proguard/proguard-client-agent.pro` and wired `proguard-maven-plugin` (`2.7.0`) + `proguard-base` (`7.6.1`) into `prepare-package`, repackaging internal desktop GUI, HID/serial/display, and helper classes into `com.zafta.client.agent.o` while keeping models, YAML config POJOs (`config.pojos.*`, `ApplicationSettings`), interfaces, Feign contracts, controllers, and Spring bean class names.
3. **Layer 4 — Stripped Custom JRE & Hardened `jpackage` Launcher:**
   - Added `exec-maven-plugin` (`3.5.0`) in `-Phardened` to create `target/custom-jre` via `jlink.exe` without `jdk.jdwp.agent`, `jdk.jdi`, or `jdk.attach`.
   - Configured `jpackage-maven-plugin` (`1.8.0`) in `-Phardened` with `-XX:+DisableAttachMechanism`, `-XX:-HeapDumpOnOutOfMemoryError`, `-Dcom.sun.management.jmxremote=false`, and `-Dqms.security.anti-debug.enabled=true`.
4. **Layer 5 — Runtime Integrity Guard, Release Verification & Docs:**
   - Added `src/main/java/com/zafta/client/agent/system/RuntimeIntegrityGuard.java` and wired `RuntimeIntegrityGuard.enforceOnBootstrap()` into `MyGuiApp.main()` and `ClientAgentApplication.main()`.
   - Added `src/test/java/com/zafta/client/agent/system/RuntimeIntegrityGuardTest.java`.
   - Added `deploy/harden-release.ps1` to verify obfuscated bytecode & stripped debug tables, archive `client-agent-mapping.txt` privately outside `dist/`, compute `target/dist/SHA256SUMS`, and optionally run Authenticode `signtool.exe`.
   - Added `supporting-docs/hardened-build-and-release-manual.md`.
