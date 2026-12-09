# Changelog — Debounce Server Disconnect Transitions & Refine Shortcut Error Handling

- **Date:** 2026-12-09
- **Branch:** `refactor/security`

## Summary of Changes
- Added `disconnectGraceSeconds` (`10s`) and `disconnectFailureThreshold` (`2`) to `config/QmsAuthProperties.java` and exposed them on `services/AgentTokenService.java`.
- Updated `services/QMSAgentService.java`:
  - Separated transport/`502`/`503`/`504` connectivity failures (`isConnectivityFailure`) from direct QMS HTTP `4xx`/`500` responses so HTTP `500` never triggers false `DISCONNECTED` / `UNVERIFIED` transitions.
  - Added `>= 2` consecutive failures and `>= 10s` elapsed grace hysteresis (`lastSuccessfulContactAt`, injectable `Clock`) before transitioning `CONNECTED -> DISCONNECTED`.
  - Refined `handleShortcutException` (`500` -> server error alert, non-auth `4xx` -> invalid request warning, avoiding duplicate `401`/`403`/`429` popups), wrapped `Alt+Up` display updates, and mapped `1003` (`STATUS_CODE_ERROR_NO_ONE_HAS_BEEN_INVOKED_YET`) in `processResponse`.
- Extended `QMSAgentConnectionStatusTest.java` with deterministic `MutableClock` coverage for hysteresis, HTTP `500`, `503`, and `1003` handling.
