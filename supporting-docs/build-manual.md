# Client-Agent Build & Release Manual

Concise action guide to build, obfuscate, Authenticode-sign, and package a new release of **`client-agent`** (`1.3.x`).

---

## 1. Prerequisites (Build Host)

| Requirement | Purpose | Verification Command |
| :--- | :--- | :--- |
| **JDK 17+** (`JAVA_HOME`) | Compiles Java 17 and provides `jlink`, `jpackage`, `jarsigner`, `keytool` | `java -version; jpackage --version` |
| **Maven 3.9+** | Runs tests, ProGuard obfuscation, and `-Phardened` packaging | `mvn -version` |
| **Windows Kits 10 (`signtool.exe`)** | Signs `client-agent.exe` launcher and `client-agent-<ver>.exe` installer | `Get-Command signtool.exe -ErrorAction SilentlyContinue` or check `C:\Program Files (x86)\Windows Kits\10\bin\*\x64\signtool.exe` |
| **Shared Zafta PKI (`qms-front/deploy/ca/`)** | Existing `root.crt`, `intermediate.crt`, and `codesign.pfx` / cert store entry | Run once from `qms-front`: `.\deploy\init-code-signing-cert.ps1 -ImportToCurrentUserStore` |

---

## 2. Build Pipeline Flowchart

```mermaid
flowchart TD
    A["1. Set New Version (pom.xml)"] --> B["2. Run Test Suite (mvn test)"]
    B --> C["3. Compile Stripped Bytecode (javac -g:none)"]
    C --> D["4. Build Custom JRE (jlink) & Pin Signer SHA-256"]
    D --> E["5. ProGuard Obfuscation (com.zafta.client.agent.o)"]
    E --> F["6. Package Executable Fat JAR (spring-boot:repackage)"]
    F --> G["7. Sign & Verify JAR (jarsigner -verify -strict)"]
    G --> H["8. jpackage Stage 1 (app-image) + Sign client-agent.exe"]
    H --> I["9. jpackage Stage 2 (exe installer) + Sign Installer EXE"]
    I --> J["10. Stage target/dist/trust/, Archive Mappings & Emit SHA256SUMS"]
```

---

## 3. Exact Build Steps (New Version)

Open PowerShell in `client-agent\client-agent\`:

### Step 1 — Bump Version (When Releasing a New Version)
```powershell
# Example: bump from 1.3.4 to 1.3.5 without backup POM files
mvn versions:set -DnewVersion=1.3.5 -DgenerateBackupPoms=false
```

### Step 2 — Run Automated Build + Test + Obfuscation + Code Signing
Choose the option matching your build environment:

- **Option A — Standard Online Build (Auto-selects `Zafta QMS Code Signing` in `Cert:\CurrentUser\My`):**
  ```powershell
  powershell -NoProfile -ExecutionPolicy Bypass -File .\deploy\build-signed-release.ps1 `
      -CaDir "G:\my-projects\react\zafta\qms-front\deploy\ca"
  ```
- **Option B — Using PFX File Directly (CI / Portable Host):**
  ```powershell
  $env:ZAFTA_SIGN_PFX_PASSWORD = "<PFX_PASSWORD>"
  powershell -NoProfile -ExecutionPolicy Bypass -File .\deploy\build-signed-release.ps1 `
      -PfxPath "G:\my-projects\react\zafta\qms-front\deploy\ca\private\codesign.pfx" `
      -CaDir "G:\my-projects\react\zafta\qms-front\deploy\ca"
  ```
- **Option C — Offline / Air-Gapped Build Host (Omit Timestamp Server):**
  ```powershell
  powershell -NoProfile -ExecutionPolicy Bypass -File .\deploy\build-signed-release.ps1 `
      -CaDir "G:\my-projects\react\zafta\qms-front\deploy\ca" -NoTimestamp
  ```
- **Option D — Direct Maven Command (If Tests Already Passed):**
  ```powershell
  mvn clean package -Phardened -DskipTests `
      -Dcodesign.thumbprint="<CERT_SHA1_THUMBPRINT>" `
      -Dcodesign.caDir="G:\my-projects\react\zafta\qms-front\deploy\ca"
  ```
- **Unsigned Local Smoke Build ONLY (Not for Production):**
  ```powershell
  mvn clean package -Phardened -DskipTests -Dcodesign.skip=true
  ```

### Step 3 — Quick Output Verification
```powershell
Get-Content .\target\dist\SHA256SUMS
Get-AuthenticodeSignature .\target\dist\client-agent-*.exe, .\target\dist\trust\trust-shared-ca.ps1 |
    Format-List Path, Status, SignerCertificate
```
Confirm all signatures report `Valid`.

---

## 4. Build Artifacts & Their Goal

| Output Path | Goal / Role | Distribute to Production? |
| :--- | :--- | :--- |
| `target/dist/client-agent-<version>.exe` | Signed teller workstation installer bundling obfuscated app, signed `client-agent.exe`, stripped `jlink` JRE, and hardened startup flags. | **Yes** (Counter PCs) |
| `target/dist/trust/trust-shared-ca.ps1` | Signed elevated script trusting Root, Intermediate (Caddy HTTPS), and CodeSigning (`TrustedPublisher`) on counter workstations. | **Yes** (Run BEFORE `.exe`) |
| `target/dist/trust/Zafta-QMS-Root-CA.crt` | Public organization Root CA (`LocalMachine\Root`). | **Yes** |
| `target/dist/trust/Zafta-QMS-Intermediate-CA.crt` | Public TLS Intermediate CA (`LocalMachine\CA` so browsers trust `https://<QMS_SERVER>`). | **Yes** |
| `target/dist/trust/Zafta-QMS-CodeSigning.cer` | Public Authenticode publisher cert (`LocalMachine\TrustedPublisher`). | **Yes** |
| `target/dist/SHA256SUMS` | SHA-256 digests verifying installer & trust bundle integrity after transfer. | **Yes** |
| `target/client-agent-<version>.jar` | ProGuard-obfuscated & `jarsigner`-signed Spring Boot JAR (already embedded in `.exe`). | Internal build artifact |
| `target/app-image/client-agent/` | Stage-1 extracted app image with signed launcher binary (`client-agent.exe`). | Internal build artifact |
| `target/proguard-archive/<timestamp>/` | Private ProGuard `mapping.txt` & `seeds.txt` for internal stack-trace `ReTrace`. | **NO — KEEP SECRET** |
| `qms-front/deploy/ca/private/` (`root.key`, `codesign.pfx`) | Private CA and Code-Signing keys. | **NO — NEVER COPY OR SHIP** |

---

## Further Reference
- Detailed engineering rules & ReTrace usage: [`hardened-build-and-release-manual.md`](./hardened-build-and-release-manual.md)
- Counter workstation deployment playbook: [`deployment-manual.md`](./deployment-manual.md)
