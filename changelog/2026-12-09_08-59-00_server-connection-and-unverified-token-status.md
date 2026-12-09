# Changelog — Server Connection Status Indicator & Unverified Token State on Disconnect

- **Date:** 2026-12-09
- **Branch:** `refactor/security`

## Summary of Changes
- Added `connected.png` and `disconnected.png` to `config/`, included them in `pom.xml`, and preserved `AppNotifier$ConnectionStatus` in `config/proguard/proguard-client-agent.pro`.
- Extended `ui/AppNotifier.java` with `ConnectionStatus` (`UNINITIALIZED`, `CONNECTED`, `DISCONNECTED`), `AuthStatus.UNVERIFIED`, and EDT-safe listener/snapshot dispatch.
- Updated `services/AgentTokenService.java` (`markServerDisconnected`, `markServerConnectedAndTokenActive`, `clearNetworkErrorCooldown`) to keep cached JWTs intact across server disconnects, surface `UNVERIFIED` while offline, and recover immediately once connectivity returns.
- Added `/qms/application/health` probe to `feign/QMSClient.java` (with `Authorization` header skipped in `config/FeignConfig.java`) so unauthenticated agents accurately report server reachability.
- Updated `services/QMSAgentService.java` to drive `CONNECTED`/`DISCONNECTED` and `UNVERIFIED`/`AUTHENTICATED` transitions from the 5s heartbeat, health probe, and shortcut calls with transition-only tray alerts.
- Updated `ui/MainFrame.java` and `ui/TrayManager.java` to render the server connection indicator beside the token indicator and display both states in the system tray tooltip.
- Added `QMSAgentConnectionStatusTest.java` covering disconnect -> `UNVERIFIED`, reconnect recovery, health probing while unauthenticated, and transition-only notifications.
