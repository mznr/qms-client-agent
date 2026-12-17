# client-agent Production Deployment Manual

Concise production rollout guide for installing **`client-agent`** (`Zafta QMS Agent`) on teller counter workstations.

> **Ecosystem Rollout Order:** 1. `QueueManagement` -> 2. `qms-front` -> **3. `client-agent`**

---

## 1. Deployment Flowchart

```mermaid
flowchart TD
    A["1. Provision Agent Client Secret & Bind Counter in QMS Web UI"] --> B["2. Install Trust Bundle on Counter PC (install-trust-certs.bat or AD GPO)"]
    B --> C["3. Verify Installer Hash & Authenticode Signature (SHA256SUMS)"]
    C --> D["4. Run Signed Installer: client-agent-X.Y.Z.exe"]
    D --> E["5. Provision DPAPI Vaults (Settings GUI or optional set-agent-credentials.ps1)"]
    E --> F["6. Lock Program Files Permissions & Launch client-agent.exe"]
    F --> G["7. Confirm Green Verified Token Status & Hardware COM/HID Connectivity"]
```

---

## 2. Step-by-Step Counter Workstation Deployment

### Step 1 — Provision Machine Credentials in QMS Web Admin
1. Log in as **Admin** on `https://<QMS_SERVER_IP>/`.
2. Open **Admin -> Agent Clients** (`/admin/agent-clients`), provision a machine credential, and copy **`client-id`** and **`client-secret`** (secret is shown once).
3. Open **Admin -> Counters** (`/admin/counters`) and bind that agent client to the target counter (setting `ipRestricted` fixed IP or DHCP dynamic IP as required).

### Step 2 — Trust the Custom Certificate Chain on the Counter PC (Run BEFORE Installer)
Copy `target\dist\trust\` (`Zafta-QMS-Root-CA.crt`, `Zafta-QMS-Intermediate-CA.crt`, `Zafta-QMS-CodeSigning.cer`, `install-trust-certs.bat`, `uninstall-trust-certs.bat`) to the teller workstation and run **as Administrator** (**PowerShell-free**):
```cmd
install-trust-certs.bat
```
*(Or in PowerShell: `.\trust-shared-ca.ps1`.)*
This configures:
- `Zafta-QMS-Root-CA.crt` -> `Cert:\LocalMachine\Root` (validates signed binaries + HTTPS)
- `Zafta-QMS-Intermediate-CA.crt` -> `Cert:\LocalMachine\CA` (validates `qms-front` browser HTTPS)
- `Zafta-QMS-CodeSigning.cer` -> `Cert:\LocalMachine\TrustedPublisher` (silences UAC / SmartScreen & enables `AllSigned` PS scripts)

*(For domain-joined branches, deploy all three certificates once via AD Group Policy instead of running the script manually on every counter PC.)*

### Step 3 — Verify Package Integrity & Signature
**PowerShell-free (`cmd.exe`):**
```cmd
certutil -hashfile client-agent-1.3.5.exe SHA256
type SHA256SUMS
```
*(Or in PowerShell: `Get-FileHash .\client-agent-*.exe -Algorithm SHA256`, `Get-Content .\SHA256SUMS`, `Get-AuthenticodeSignature .\client-agent-*.exe | Format-List Status, SignerCertificate, TimeStamperCertificate`.)*
Confirm `Status` is `Valid` and SHA-256 matches `SHA256SUMS`.

### Step 4 — Install `client-agent-<version>.exe`
Run `client-agent-<version>.exe` (default install directory `C:\Program Files\Zafta\client-agent\`).
- On the **Shortcuts** step, optionally check **Start automatically when Windows starts** (unchecked by default) to create an All Users Startup shortcut (`C:\ProgramData\Microsoft\Windows\Start Menu\Programs\Startup`) that auto-launches the tray agent on Windows login and is preserved across upgrades. *(If multiple Windows accounts log in on the counter PC, provision DPAPI credentials with `-Scope LocalMachine`.)*

### Step 5 — Configure Counter Settings, Credentials & Settings Password (Windows DPAPI)
All base runtime configuration (`application.yml` with `server.port: 6601`, `logback-spring-prod.xml`, UI icons, and banners) is bundled inside the code-signed JAR (`src\main\resources\`); external `config\application.yml` files are ignored in production (`ClientAgentApplication` + `-Dspring.profiles.active=prod`). `zafta.counter.id`, `zafta.counter.displayId`, `zafta.counter.currentDisplayId`, `qms.server.url`, `qms.auth.*`, and `info.app.*` are managed cleanly in DPAPI or code (`DOT_MATRIX_HID` welcome text, on-duration, and internal display IDs are managed per counter in QMS and synced dynamically to `client-agent` over USB HID):
Attach any USB/serial counter display hardware before counter operations. For `DOT_MATRIX_HID` displays, configure welcome text, on-duration, test numbers, and internal display ID changes/rollbacks centrally from **QMS -> پیکربندی -> نمایشگر مرکزی** (or trigger manual sync via `Alt + Arrow Up`).

Then provision the DPAPI vaults (`agent-credentials.dpapi` and `settings-auth.dpapi`) using **either**:
- **Optional Headless/CLI Script (Machine-wide in elevated PowerShell):**
  ```powershell
  .\deploy\set-agent-credentials.ps1 `
    -CounterId "<COUNTER_ID>" `
    -ServerUrl "http://<QMS_SERVER_IP>:6600" `
    -ClientId "<PROVISIONED_CLIENT_ID>" `
    -PromptSettingsPassword `
    -Scope LocalMachine `
    -Verify
  ```
- **Or Counter Operator GUI (No Admin Needed):** Launch `client-agent.exe`, click **تعیین رمز تنظیمات** (or click **تنظیمات** directly), create the Settings access password, then save `Counter ID`, `Server URL`, `Client ID`, and `Client Secret` into `%LOCALAPPDATA%\Zafta\client-agent\`.

See [`agent-configuration-manual.md`](./agent-configuration-manual.md) for simple step-by-step setup, password reset recovery, and secret rotation instructions.

### Step 6 — Workstation Permissions & Launch
- Ensure standard teller Windows accounts have **Read & Execute** (not Modify/Write) under `C:\Program Files\client-agent\` so hardened binaries and `.cfg` flags cannot be modified.
- Launch `client-agent.exe` (and add shortcut to Windows Startup if counters auto-start the tray agent).

### Step 7 — Smoke Verify
1. Check the system tray icon / status window shows **Verified (`token_verified.png`)**.
2. Confirm a test call/recall updates the assigned counter and central display cleanly (remember: `1013` indicates an unassigned queue on the counter, whereas `401` indicates mismatched `client-id`/`client-secret`).

---

## Further Reference
- Counter PC Configuration & Secret Rotation Guide: [`agent-configuration-manual.md`](./agent-configuration-manual.md)
- Full security, WDAC/AV allowlist, and ReTrace notes: [`hardened-build-and-release-manual.md`](./hardened-build-and-release-manual.md)
- Detailed RBAC/Agent provisioning reference: `QueueManagement/supporting-docs/rbac-jwt-ssp-security-operations-guide.md`
