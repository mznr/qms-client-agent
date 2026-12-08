# Changelog - Build Log Cleanup & Release Script Refinements (`2026-12-08`)

## Summary
Applied symmetric test log cleanup, Surefire JVM flag cleanup, ProGuard `jmods` note suppression, `jarsigner` stderr handling, config log exclusion, surgical `pom.xml` version replacement, and automatic transcript capture under `target/release-logs/`.

## Changes
- **Added [`src/test/resources/logback-test.xml`](../src/test/resources/logback-test.xml):** Keeps `<root level="WARN">` while silencing expected negative-test logs in `RuntimeIntegrityGuard`, `AgentErrorDecoder`, and `AgentTokenService`.
- **Updated [`pom.xml`](../pom.xml) & [`config/proguard/proguard-client-agent.pro`](../config/proguard/proguard-client-agent.pro):** Added `maven-surefire-plugin` `-XX:+EnableDynamicAgentLoading -Xshare:off`, excluded `*-log.txt`/`*.log`/`*.bak`/`*.tmp` from `copy-config-to-jpackage-input`, and suppressed ProGuard `module-info`/`jdk.internal.**` notes.
- **Updated [`deploy/harden-release.ps1`](../deploy/harden-release.ps1) & [`deploy/release.ps1`](../deploy/release.ps1):** Added safe native stderr capture for `keytool`/`jarsigner`, surgical `<version>` replacement, and automatic `target/release-logs/release-<timestamp>.log` capture.
