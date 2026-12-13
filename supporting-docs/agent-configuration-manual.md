# Zafta QMS Client-Agent — Counter PC Configuration Manual

This guide explains how to protect Settings access with a password, configure the **Counter ID**, **Server URL**, and **Client Credentials** (`Client ID` & `Client Secret`), and rotate secrets cleanly on a Teller/Counter PC.

---

## 1. Where Settings & Secrets Are Stored

To prevent unauthorized viewing or tampering inside the installation folder, `client-agent` bundles read-only bootstrap YAML inside the code-signed JAR (`src\main\resources\application.yml`) with external YAML overrides disabled in production, and stores all runtime configuration inside **Windows DPAPI encrypted vaults**:

| Data | Vault File | Protection |
| :--- | :--- | :--- |
| **Counter ID, Server URL, Client ID, Client Secret** | `agent-credentials.dpapi` | Encrypted with Windows DPAPI + application entropy (bound to this Windows user/PC) |
| **Settings Access Password** | `settings-auth.dpapi` | Salted `PBKDF2-HMAC-SHA256` (`120,000` rounds) password & Master Recovery Key hashes encrypted with Windows DPAPI, with persisted escalating lockout (`5->30s`, `8->120s`, `10->600s`, `12->Hard Lock`) |
| **Internal Bootstrap Port Setting** | `src\main\resources\application.yml` | Signed **read-only** JAR default (`server.port: 6601`; external `config\application.yml` overrides removed) |

For each `.dpapi` file, `client-agent` checks:
1. **Current Windows User Vault** (written by the GUI without needing Admin rights):
   `%LOCALAPPDATA%\Zafta\client-agent\`
2. **Counter PC Shared / Pre-Provisioned Vault** (written by IT Admin with `-Scope LocalMachine`):
   `app\config\` (next to `client-agent.exe`) or `config\` in workspace runs

---

## 2. Setting & Changing the Settings Access Password

Access to the **تنظیمات (Settings)** dialog is protected by a password that follows QMS complexity rules (**8–128 English printable characters with no spaces**, containing uppercase `A–Z`, lowercase `a–z`, digit `0–9`, and special character such as `!@#$%`, with no repeated/sequential patterns).

### First-Time Password Setup (GUI) & Master Recovery Key
- Click **تعیین رمز تنظیمات (Set Settings Password)** on the main window, **or** click **تنظیمات (Settings)** directly — the app will prompt you to create a password first.
- Enter **رمز عبور جدید** and **تکرار رمز عبور جدید**, then click **ذخیره**.
- Immediately save or copy the one-time **25-character Master Recovery Key** (`XXXXX-XXXXX-XXXXX-XXXXX-XXXXX`) shown in the Recovery Key dialog.
- Once saved, the button automatically changes to **تغییر رمز تنظیمات**.

### Changing an Existing Password (GUI)
1. Click **تغییر رمز تنظیمات (Change Settings Password)**.
2. Enter **رمز عبور فعلی (Current Password)**, **رمز عبور جدید (New Password)**, and **تکرار رمز عبور جدید (Confirm Password)**.
3. Click **ذخیره** and store the newly rotated Master Recovery Key.

### Brute-Force Protection & Persistent Lockout
Failed password attempts are persisted across restarts (`settings-auth.dpapi`, or `settings-lockout.dpapi` when `LocalMachine` config folders are read-only):
- **5–7 failed attempts:** `30s` cooldown
- **8–9 failed attempts:** `120s` cooldown
- **10–11 failed attempts:** `600s` cooldown
- **12 failed attempts:** **Permanent Hard Lock** — password unlock is blocked until reset with the **Master Recovery Key** (max `5` recovery guesses) or the IT Admin PowerShell script.

### If the Settings Password Is Forgotten (GUI Recovery Key or IT Fallback)
- **In GUI:** Click **فراموشی رمز عبور؟** in the Unlock dialog (or **فراموشی رمز فعلی؟** in Change Password), enter your **25-character Master Recovery Key**, set a new password, and save the new Recovery Key.
- **IT Fallback:** Run `set-agent-credentials.ps1 -ResetSettingsPassword` (with `-Scope LocalMachine` in an elevated PowerShell if provisioned machine-wide, or without `-Scope` for CurrentUser), then set a fresh password on next launch.

---

## 3. Method A — Configure Settings Using the App GUI (No Admin Needed)

Because all GUI changes save to `%LOCALAPPDATA%\Zafta\client-agent\`, standard teller accounts do **not** need Windows Administrator rights.

1. Open **Zafta Client-Agent** and click **تنظیمات (Settings)**, then enter your Settings password.
2. Enter:
   - **شناسه باجه (Counter ID):** Counter number in QMS (for example, `1`).
   - **آدرس سرور (Server URL):** QMS server IP or hostname (for example, `192.168.1.10`).
   - **شناسه کلاینت (Client ID):** Agent ID from QMS Admin (**Admin → Agent Clients**, e.g. `agent_counter_1`).
   - **کلید امنیتی (Client Secret):** Paste the one-time secret copied from QMS Admin *(already-saved secrets appear masked as filled circles `••••••••••••` and remain protected even if **نمایش کلید امنیتی جدید** is checked; leave untouched to preserve the existing secret, or click and type to rotate it)*.
3. Click **ذخیره (Save)** and confirm.
   - **All 4 settings (`Counter ID`, `Server URL`, `Client ID`, `Client Secret`) apply immediately at runtime** — **no restart is required**. Within a few seconds, check the connection and token status icons.

---

## 4. Method B — Configure Using PowerShell (Recommended for IT Rollout)

Use `deploy\set-agent-credentials.ps1` in PowerShell:

### Interactive Menu (Prompts Securely)
```powershell
.\deploy\set-agent-credentials.ps1 -Verify
```
Choose `[1]` Counter settings & credentials, `[2]` Settings password, or `[3]` Both.

### One-Line Pre-Provisioning for Any User on This PC (`LocalMachine`, Admin PowerShell)
```powershell
.\deploy\set-agent-credentials.ps1 `
  -CounterId "1" `
  -ServerUrl "http://192.168.1.10:6600" `
  -ClientId "agent_counter_1" `
  -PromptSettingsPassword `
  -Scope LocalMachine `
  -Verify
```

---

## 5. Rotating a Compromised or Expired Client Secret

1. In **qms-front**, open **Admin → Agent Clients** (`/admin/agent-clients`) and click **تولید کلید جدید (Rotate Secret)**.
2. Copy the new one-time `Client Secret`.
3. On the counter PC:
   - **GUI:** Open **تنظیمات** (unlock with Settings password), paste the new secret in **کلید امنیتی جدید**, and click **ذخیره** (re-authenticates automatically in <= 5 seconds).
   - **Or PowerShell:** `.\deploy\set-agent-credentials.ps1 -ClientId "<client-id>" -Verify` (preserves existing `CounterId`/`ServerUrl`, then restart `client-agent`).

---

## 6. Quick Troubleshooting

| Symptom | Cause | Fix |
| :--- | :--- | :--- |
| Tray alert: *"اعتبارنامه کلاینت باجه تنظیم نشده"* | `Client ID` / `Client Secret` not yet stored in DPAPI vault. | Open **تنظیمات** or run `.\deploy\set-agent-credentials.ps1` and save credentials. |
| HTTP `401` / Red token icon after copying app folder | `.dpapi` file was copied from another PC/user, or secret was rotated on server. | Windows DPAPI blobs cannot move across PCs; re-save settings/credentials directly on this PC. |
| Forgotten Settings password | No backdoor password exists in code. | Run `.\deploy\set-agent-credentials.ps1 -ResetSettingsPassword` (pass `-Scope LocalMachine` if IT pre-provisioned). |
| Settings password rejected when creating/changing | Does not meet complexity rules (8+ chars, upper, lower, digit, special, no `clientId`, no `12345`/`aaaa`). | Enter a compliant password satisfying all 4 character classes. |
