# Changelog — Per-Counter `DOT_MATRIX_HID` Sync, USB Verification & Config Removal

- **Date:** 2026-12-10
- **Branch:** `refactor/security` (`client-agent` + `QueueManagement` + `qms-front`)

## Summary of Changes
- Removed `zafta.counter.displayId` and `zafta.counter.currentDisplayId` from `config/application.yml` and `@Value` bindings from `CounterHIDDisplayService.java`.
- Added `CounterHidDisplayConfigDTO`, `CounterHidDisplayAckRequest`, and `CounterHeartbeatSyncPayload` models plus `GET`/`POST /api/v1/display-configs/hid-counter/{counterId}(/ack)` endpoints in `QMSClient`.
- Hardened `CounterHIDDisplayService`:
  - Fixed `hidDeviceDetached` to close the stale device and clear `handle = null`.
  - Serialized USB HID writes under `hidLock`, added live `isHidDisplayPhysicallyConnected()` checks (`isOpen()` + `hidServices.getAttachedHidDevices()`), and made `SetText`, `SetId`, `SetOnDuration`, and `displayNumberOnMatrix` return `boolean` requiring positive byte writes.
  - Added async auto-sync via heartbeat piggyback (`QMSAgentService.sendHeartbeat`), USB attach events, and manual `Alt + Arrow Up` triggers, reporting `APPLIED` / `DETACHED` / `WRITE_FAILED` ACKs back to `QueueManagement` so `Counter.displayId` is never committed when a display is unplugged or write fails.
- Added unit coverage in `CounterHIDDisplayServiceTest.java` and updated `supporting-docs/deployment-manual.md`.
