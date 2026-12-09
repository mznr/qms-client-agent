# Zafta QMS Client-Agent — Counter PC Configuration Manual

This guide explains how to configure the QMS server connection, counter number, and protected **Client Credentials** (`Client ID` & `Client Secret`) on a Teller/Counter PC.

---

## 1. Where Settings & Secrets Are Stored

To protect workstation credentials against unauthorized viewing or copying:

| Data | Where It Lives | Security |
| :--- | :--- | :--- |
| **Counter ID & Server URL** (`zafta.counter.id`, `qms.server.url`) | `config\application.yml` (or `app\config\application.yml`) | Plain configuration (non-secret) |
| **Client ID & Client Secret** | Windows DPAPI Encrypted Vault (`agent-credentials.dpapi`) | Encrypted by Windows DPAPI + application entropy; cannot be decrypted if copied to another PC |

`client-agent` checks for encrypted credentials in this order:
1. **Current Windows User Vault** (written by the GUI Settings dialog or default PowerShell script):
   `%LOCALAPPDATA%\Zafta\client-agent\agent-credentials.dpapi`
2. **Counter PC Shared / Pre-Provisioned Vault** (written by IT Admin with `-Scope LocalMachine`):
   `config\agent-credentials.dpapi` (or `app\config\agent-credentials.dpapi`)
3. **Environment Variables** *(optional automation fallback)*: `QMS_AGENT_CLIENT_ID` and `QMS_AGENT_CLIENT_SECRET`

> Never put `client-secret` inside `config\application.yml`.

---

## 2. Method A — Configure Using the App GUI (Easiest for Operators)

You do **not** need Windows Administrator permissions to set or update credentials this way.

1. Double-click the **Zafta Client-Agent** tray icon (or open its main window) and click **تنظیمات (Settings)**.
2. Enter the configuration password (`AryaZ@` or branch config password).
3. Fill in the fields:
   - **شناسه باجه (Counter ID):** Counter number assigned in QMS (for example, `1`).
   - **آدرس سرور (Server URL):** QMS server IP or hostname (for example, `192.168.1.10`).
   - **شناسه کلاینت (Client ID):** Agent ID from QMS Admin (**Admin → Agent Clients**, e.g. `agent_counter_1`).
   - **کلید امنیتی جدید (Client Secret):** Paste the one-time secret copied from QMS Admin.
     - *If a secret is already stored, the dialog shows a green DPAPI status line. Leave the secret box blank if you only want to keep the existing secret.*
4. Click **ذخیره (Save)** and confirm.
   - If you only changed **Client ID / Client Secret**, the agent reloads and authenticates **automatically within a few seconds** — no restart required.
   - If you changed **Counter ID / Server URL**, close and reopen `client-agent` when prompted *(requires write permission to the installation `config\` folder if changed)*.

---

## 3. Method B — Configure Using PowerShell (Recommended for IT Rollout)

Use `deploy\set-agent-credentials.ps1` from PowerShell to encrypt and save credentials cleanly without typing in the GUI.

### Option 1: Interactive Prompt (Current Windows User — No Admin Needed)
Run from the `client-agent` folder:
```powershell
.\deploy\set-agent-credentials.ps1 -Verify
```
You will be prompted for the `Client ID` and masked `Client Secret`. The encrypted file is saved to `%LOCALAPPDATA%\Zafta\client-agent\agent-credentials.dpapi`.

### Option 2: Pre-Provision for Any Teller Account on This PC (`LocalMachine`)
Run in an **elevated (Administrator) PowerShell** if installed under `C:\Program Files\client-agent`:
```powershell
.\deploy\set-agent-credentials.ps1 -ClientId "agent_counter_1" -Scope LocalMachine -Verify
```
This encrypts credentials to the installation's `config\agent-credentials.dpapi` for all Windows user accounts on that counter PC.

---

## 4. Rotating a Compromised or Expired Secret

1. In **qms-front**, open **Admin → Agent Clients** (`/admin/agent-clients`) and click **تولید کلید جدید (Rotate Secret)**.
2. Copy the newly displayed one-time `Client Secret`.
3. On the counter PC:
   - **GUI:** Open **تنظیمات**, paste the new secret in **کلید امنیتی جدید**, keep **Client ID**, and click **ذخیره**.
   - **Or PowerShell:** Re-run `.\deploy\set-agent-credentials.ps1 -ClientId "<client-id>" -Verify` (and restart `client-agent` if updated externally via PowerShell).
4. Within 5 seconds, check the main window status icons.

---

## 5. Status Icons Quick Check

| Connection Icon | Token Icon | Meaning & Action |
| :--- | :--- | :--- |
| Green (**Connected**) | Green (**Token Active**) | Normal operation; agent is connected and authenticated. |
| Red (**Disconnected**) | Yellow (**Unverified**) | Server stopped/offline; agent pauses auth errors and auto-reconnects when server returns. |
| Green (**Connected**) | Red (**No Token / Error**) | Missing or wrong `Client ID` / `Client Secret`, or blocked counter IP in QMS Admin. Open **تنظیمات** and re-enter valid credentials. |

---

## 6. Quick Troubleshooting

| Symptom | Cause | Fix |
| :--- | :--- | :--- |
| Tray alert: *"اعتبارنامه کلاینت باجه تنظیم نشده"* | No `.dpapi` vault or env vars configured on this PC yet. | Set `Client ID` + `Client Secret` via GUI **تنظیمات** or `.\deploy\set-agent-credentials.ps1`. |
| HTTP `401` / Red token icon after copying app folder | `.dpapi` file was copied from another PC/user, or secret was rotated on server. | Windows DPAPI keys are machine/user-bound. Re-save credentials directly on this PC. |
| GUI error when changing **Counter ID / Server URL** | App is installed under `Program Files` and operator lacks write rights to `application.yml`. | Ask IT to run `client-agent` once as Administrator for `Counter ID`/`Server URL`. Normal credential rotation (`Client Secret`) still works without Admin rights. |
