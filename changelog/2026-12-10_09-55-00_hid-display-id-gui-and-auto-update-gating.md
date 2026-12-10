# Changelog — `client-agent` GUI Display ID Indicator (`نمایشگر X`) & HID Auto-Update Gating

- **Date:** 2026-12-10
- **Branch:** `refactor/security` (`client-agent` + `QueueManagement` + `qms-front`)

## Summary of Changes
- Added `CounterDisplayInfo(DisplayType, Integer)` listener support in `AppNotifier` and rendered a bold `نمایشگر <displayId>` label beside `باجه <counterId>` in `MainFrame`'s status bar whenever `displayType == DOT_MATRIX_HID` (hiding automatically for other display types, keeping the last known label across transient server disconnects, and resetting when `counterId` changes).
- Extended `CounterHeartbeatSyncPayload` (`displayType`, `currentDisplayId`, `autoUpdate`, `hasPendingManualSync`) and `CounterHidDisplayConfigDTO` (`autoUpdate`, `pendingManualSync`).
- Updated `QMSAgentService` and `CounterHIDDisplayService` to push live display metadata from startup, heartbeats, and `change-id` ACKs, and to skip background USB-attach/heartbeat setting overwrites when `autoUpdate == false` while still executing `Alt + Arrow Up`, explicit `Force Sync`, `Change ID`, and `Test Display` commands.
- Added unit coverage in `CounterHIDDisplayServiceTest`.
