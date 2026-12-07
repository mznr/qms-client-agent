# Changelog — Auth Failure Cooldown, Single Transition Alerts, GUI Token Status Badge & Shortcut Hardening

- **Date:** 2026-12-07
- **Branch:** `refactor/security`

## Summary of Changes
1. **Authentication State Machine & Notification De-Duplication:**
   - Added `QmsAuthProperties.failureCooldownSeconds` (default `60`).
   - Added `AppNotifier.AuthStatus` state tracking (`UNINITIALIZED`, `MISSING_CREDENTIALS`, `AUTH_REJECTED`, `NETWORK_ERROR`, `AUTHENTICATED`), state-transition notification deduplication, and `60s` cooldown in `AgentTokenService` so missing or rejected credentials (`401`) emit a single `ERROR` tray notification per failure state and log subsequent retries quietly without flooding.
   - Updated `AgentErrorDecoder` (`invalidateIfTokenPresent()`) to throw `RetryableException` on `401` only when a cached token existed prior to rejection, eliminating immediate retry loops and duplicate banners.
   - Updated `QMSAgentService` to skip `/qms/heartbeat/{counterId}` calls while unauthenticated and guard keyboard shortcuts against unauthenticated calls and unhandled `FeignException`/`401` exceptions (stopping misleading `"server unreachable"` banners during auth errors and fixing the `"ناشناخته"` typo).
2. **Swing GUI & System Tray Credential Status Indicator:**
   - Added `config/no_token.png`, `config/token_not_verified.png`, and `config/token_verified.png` to `client-agent` (included in `pom.xml` `<resources>`) and rendered a live auth status badge in `MainFrame` + tooltip in `TrayManager`.
   - Updated `config/proguard/proguard-client-agent.pro` to preserve `AppNotifier$AuthStatus`.
3. **Tests:**
   - Extended `AgentAuthAndFeignInterceptorTest` verifying transition-only alerts, `60s` cooldown enforcement, non-retryable `401` without cached token, and clean recovery.
