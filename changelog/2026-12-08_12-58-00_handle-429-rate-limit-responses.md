# Changelog — Support HTTP `429` & Status Code `1086` Rate Limit Responses

- **Date:** 2026-12-08
- **Branch:** `refactor/security`

## Summary of Changes
- Added `STATUS_CODE_ERROR_TOO_MANY_REQUESTS = 1086` to `interfaces/StatusCodes.java`.
- Updated `config/AgentErrorDecoder.java` to log and raise a clear tray warning notification on HTTP `429 Too Many Requests`.
