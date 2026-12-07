# Changelog: Counter Agent Machine Auth & Feign Bearer Integration (`client-agent`)

- **Date:** 2026-12-07
- **Branch:** `refactor/security`
- **Scope:** `config/application.yml`, `QmsAuthProperties`, `QmsAuthConfig`, `AgentTokenService`, `FeignConfig`, `AgentErrorDecoder`, `proguard-client-agent.pro`.

## Summary of Changes
1. **External Machine Credentials & YAML Preservation:**
   - Added `qms.auth.client-id` (`QMS_AGENT_CLIENT_ID`) and `qms.auth.client-secret` (`QMS_AGENT_CLIENT_SECRET`) to `config/application.yml` and bound via `QmsAuthProperties` (`QmsAuthConfig` / `QmsConfig` updated so `YamlConfigService.save(...)` preserves auth properties).
2. **Token Lifecycle & Feign Recovery:**
   - Added `AgentTokenService` with single-flight `ReentrantLock` synchronization for `POST /api/v1/auth/agent/token`, proactive refresh via `/api/v1/auth/agent/refresh` within `refreshSkewSeconds`, and tray error alerts.
   - Updated `FeignConfig` (`RequestInterceptor` attaching `Authorization: Bearer <token>`, `Retryer`) and added `AgentErrorDecoder` (token invalidation + retry on `401`; sanitized tray notification on `403`).
   - Updated `config/proguard/proguard-client-agent.pro` to preserve auth config and token service classes under `-Phardened`.
3. **Verification:**
   - Added `AgentAuthAndFeignInterceptorTest` and executed `.\mvnw.cmd clean compile prepare-package -Phardened` plus `.\mvnw.cmd clean test`: **6 tests run, 0 failures, 0 errors, 0 skipped**.
