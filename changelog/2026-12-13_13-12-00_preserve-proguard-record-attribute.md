# Changelog: Preserve ProGuard `Record` Attribute and Record Members

**Date:** 2026-12-13  
**Branch:** `refactor/security`

## Changes
- **[deploy/proguard/proguard-client-agent.pro](../deploy/proguard/proguard-client-agent.pro)**
  - Added `Record,PermittedSubclasses,NestHost,NestMembers` to `-keepattributes` for Java 17 record/sealed/nest metadata parity with `QueueManagement`.
  - Added `-keepclassmembers class * extends java.lang.Record { *; }` to future-proof Java `record` serialization in hardened builds.
