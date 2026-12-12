# Client-Agent Hardened Build and Release Manual

## 1. Purpose and Threat Model
This manual documents the multi-layer anti-reverse-engineering hardening pipeline implemented in **client-agent** (`Zafta QMS Agent`).  
Because `client-agent` installs directly on teller/operator workstations (which carry lower physical/OS trust than backend servers), the build strips compiler debug metadata, obfuscates internal desktop/protocol/HID classes with ProGuard, bundles a stripped `jlink` JRE without debugger/attach modules, locks JVM flags via `jpackage`, and rejects debugger/instrumentation agents at startup.

---

## 2. Layer-by-Layer Architecture

| Layer | Protection Mechanism | Implementation Artifact | Lifecycle / Timing |
| --- | --- | --- | --- |
| **Layer 1: Packaging & Installer Hygiene** | Moves bundled runtime assets (`application.yml`, Logback prod configs, UI PNGs, banners) into `src/main/resources/` inside the code-signed JAR (removing external `application.yml` overrides), separates `-dev` overrides into `dev-config/` and ProGuard rules into `deploy/proguard/`, stages only `splash.png` at `app/` root, and enforces `$CheckDevConfigs = $true` with zero `installer-input/config/` leaks. | `pom.xml` (`copy-branding-to-jpackage-input`), `deploy/harden-release.ps1` | Maven `package` phase |
| **Layer 2: Compiler Debug Stripping** | Compiles classes with `javac -g:none` (`<debug>false</debug>`) to strip line numbers and local variable names while preserving `MethodParameters` (`<parameters>true</parameters>`) for Spring MVC parameter binding. | `pom.xml` (`-Phardened` profile -> `maven-compiler-plugin`) | Maven `compile` phase |
| **Layer 3: ProGuard Bytecode Obfuscation** | Repackages internal services, HID/serial/display logic, Swing UI components, and helpers into `com.zafta.client.agent.o`; strips `SourceFile`/`LineNumberTable`/`LocalVariableTable`; replaces `SourceFile` with `ProGuard`; preserves models, YAML POJOs (`config/pojos/**`, `ApplicationSettings`), interfaces, Feign contracts, MVC controllers, and Spring bean class names. | `deploy/proguard/proguard-client-agent.pro`, `pom.xml` (`proguard-maven-plugin` `2.7.0` + `proguard-base` `7.6.1`) | Maven `prepare-package` phase (before `spring-boot:repackage`) |
| **Layer 4: Custom Stripped JRE & Anti-Attach Launcher** | Builds a compressed minimal runtime via `jlink` (`--strip-debug --no-header-files --no-man-pages --compress=zip-6`) omitting `jdk.jdwp.agent`, `jdk.jdi`, and `jdk.attach`; packages `.exe` with `-XX:+DisableAttachMechanism`, `-XX:-HeapDumpOnOutOfMemoryError`, `-Dcom.sun.management.jmxremote=false`, and `-Dqms.security.anti-debug.enabled=true`. | `pom.xml` (`exec-maven-plugin` `jlink` + `jpackage-maven-plugin` `1.8.0`) | Maven `prepare-package` (`jlink`) & `package` (`jpackage`) phases |
| **Layer 5: Runtime Self-Protection & Full-Chain Code Signing** | `RuntimeIntegrityGuard` rejects JDWP/`-javaagent:` flags AND verifies signed JAR integrity against the pinned `Zafta QMS Code Signing` SHA-256 fingerprint (`META-INF/zafta-codesign.properties` + `-Dqms.security.code-sign.required=true`); `-Phardened` runs two-stage `jpackage` (`app-image` -> signed `client-agent.exe` -> signed `client-agent-<version>.exe`), `jarsigner`, signed `target/dist/trust/`, mapping archival, and `SHA256SUMS`. | `RuntimeIntegrityGuard.java`, `MyGuiApp.java`, `ClientAgentApplication.java`, `deploy/harden-release.ps1`, `deploy/build-signed-release.ps1` | Runtime bootstrap (`main()`) & Maven `prepare-package`/`package` phases |

---

## 3. Standard Development vs. Hardened Release Commands

### 3.1 Normal Development & Testing (No Obfuscation)
Standard Maven runs preserve debug symbols and leave `qms.security.anti-debug.enabled` disabled by default so IDE debugging and Mockito unit tests work normally:

```powershell
# Run unit & context tests
mvn test

# Standard debuggable package
mvn package -DskipTests
```

### 3.2 Hardened Release Build (`-Phardened`)
Always validate `mvn test` first, then run `-Phardened -DskipTests`:

```powershell
# Step 1: Run automated tests
mvn test

# Step 2: Build obfuscated fat JAR, custom jlink JRE, and hardened Windows .exe installer
mvn clean package -Phardened -DskipTests
```

**Execution Flow Inside `mvn clean package -Phardened -DskipTests` (or `.\deploy\build-signed-release.ps1`):**
1. `compile`: Compiles `Java 17` sources with `<debug>false</debug>` (`-g:none`) and `<parameters>true</parameters>`.
2. `prepare-package` (`exec-maven-plugin` `prepare-obfuscation-and-jre`): Moves un-obfuscated classes to `target\classes-raw` and builds `target\custom-jre` via `jlink.exe`.
3. `prepare-package` (`exec-maven-plugin` `inject-codesign-metadata`): Unless `-Dcodesign.skip=true`, resolves the signing certificate and writes the pinned public SHA-256 fingerprint into `target\classes-raw\META-INF\zafta-codesign.properties` (`codesign.enforced=true`).
4. `prepare-package` (`proguard-maven-plugin`): Applies `deploy\proguard\proguard-client-agent.pro` (`target\classes-raw` -> `target\classes`), keeping `zafta-codesign.properties`, and writes `target\proguard-mapping\client-agent-mapping.txt`.
5. `package` (`maven-jar-plugin` + `spring-boot:repackage`): Builds executable `target\client-agent-<version>.jar` containing obfuscated bytecode and pinned signer metadata.
6. `package` (`exec-maven-plugin` `package-and-sign-hardened` -> `deploy\harden-release.ps1 -Mode FullRelease`):
   - Signs `target\client-agent-<version>.jar` with `jarsigner.exe` (`SHA256withRSA`, RFC 3161 timestamp unless empty) and runs `jarsigner -verify -strict` against `root.crt`.
   - Builds **Stage 1 `jpackage --type app-image`** (`target\app-image\client-agent\`) with `-Dqms.security.anti-debug.enabled=true` and `-Dqms.security.code-sign.required=true`.
   - Signs installed launcher `target\app-image\client-agent\client-agent.exe` via Windows Kits `signtool.exe /fd SHA256`.
   - Builds **Stage 2 `jpackage --type exe --app-image ...`** -> `target\dist\client-agent-<version>.exe` and signs it with `signtool.exe`.
   - Stages `target\dist\trust\` (`Zafta-QMS-Root-CA.crt`, `Zafta-QMS-Intermediate-CA.crt`, `Zafta-QMS-CodeSigning.cer`, and signed `trust-shared-ca.ps1`).
   - Verifies ProGuard `.o` obfuscation, stripped debug tables, zero mapping/key leaks, archives mappings, and writes `target\dist\SHA256SUMS`.

### 3.3 Building Signed Releases (Recommended One-Command Workflow)
```powershell
# Recommended: runs mvn test + full hardened signed build (auto-selects 'Zafta QMS Code Signing' in Cert:\CurrentUser\My, or reads PFX/env)
.\deploy\build-signed-release.ps1

# Explicit PFX workflow:
$env:ZAFTA_SIGN_PFX_PASSWORD = "<PFX_PASSWORD>"
.\deploy\build-signed-release.ps1 -PfxPath "G:\my-projects\react\zafta\qms-front\deploy\ca\private\codesign.pfx" `
    -CaDir "G:\my-projects\react\zafta\qms-front\deploy\ca"

# Air-gapped / offline build host:
.\deploy\build-signed-release.ps1 -NoTimestamp

# Direct Maven invocation:
mvn clean package -Phardened -DskipTests `
    -Dcodesign.thumbprint="YOUR_40_CHAR_THUMBPRINT" `
    -Dcodesign.caDir="G:\my-projects\react\zafta\qms-front\deploy\ca"

# Unsigned local dev smoke build ONLY:
mvn clean package -Phardened -DskipTests -Dcodesign.skip=true
```
Standalone post-build re-signing / verification (`-Mode VerifyAndSignOnly`) remains available via `.\deploy\harden-release.ps1`.

---

### 3.4 Custom Zafta QMS PKI Setup, Signing & Counter Workstation Trust

`client-agent` shares the organization Root CA created in **`qms-front\deploy\ca\`** (`root.crt` + `private\root.key`).

#### Step 1: Check for an Existing Code Signing Certificate on This Build Host
```powershell
Get-ChildItem Cert:\CurrentUser\My, Cert:\LocalMachine\My -CodeSigningCert |
    Format-List Subject, Issuer, Thumbprint, NotAfter, HasPrivateKey, PSParentPath
```

#### Step 2: Generate the Custom Zafta Code Signing Certificate (Once on Build Host)
From `qms-front`:
```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\deploy\init-code-signing-cert.ps1 -ImportToCurrentUserStore
```
This issues a 10-year RSA-3072 Code Signing certificate (`CN=Zafta QMS Code Signing, O=Zafta`, EKU `1.3.6.1.5.5.7.3.3`) under `qms-front\deploy\ca\`: `private\codesign.pfx` (private key — keep strictly offline), `codesign.cer` (public cert), and `codesign.sha256.txt` (SHA-256 pin).

#### Step 3: Trust the Custom Certificate Chain on Every Teller Counter Workstation
> **Important:** Apply trust **before** launching `client-agent-<version>.exe` on a counter PC so Windows UAC / SmartScreen and browsers opening `https://<QMS_SERVER>` trust both the installer/executable and Caddy HTTPS cleanly.

- **Option A — One-Click Script on Standalone Counter Workstations:**  
  Copy `target\dist\trust\` (`Zafta-QMS-Root-CA.crt`, `Zafta-QMS-Intermediate-CA.crt`, `Zafta-QMS-CodeSigning.cer`, `trust-shared-ca.ps1`) to the counter PC and run **as Administrator**:
  ```powershell
  .\trust-shared-ca.ps1
  ```
  This installs `Zafta-QMS-Root-CA.crt` -> `Cert:\LocalMachine\Root`, `Zafta-QMS-Intermediate-CA.crt` -> `Cert:\LocalMachine\CA`, and `Zafta-QMS-CodeSigning.cer` -> `Cert:\LocalMachine\TrustedPublisher`.
  Equivalent manual `certutil.exe` commands:
  ```powershell
  certutil.exe -addstore -f "Root" Zafta-QMS-Root-CA.crt
  certutil.exe -addstore -f "CA" Zafta-QMS-Intermediate-CA.crt
  certutil.exe -addstore -f "TrustedPublisher" Zafta-QMS-CodeSigning.cer
  ```

- **Option B — Active Directory Group Policy (Recommended for Branch Teller PCs):**  
  1. Open `gpmc.msc` -> `Computer Configuration -> Policies -> Windows Settings -> Security Settings -> Public Key Policies`:
     - **Trusted Root Certification Authorities**: Import `Zafta-QMS-Root-CA.crt`.
     - **Intermediate Certification Authorities**: Import `Zafta-QMS-Intermediate-CA.crt`.
     - **Trusted Publishers**: Import `Zafta-QMS-CodeSigning.cer`.
  2. Run `gpupdate /force` on teller PCs.

#### Step 4: Verify Signatures
```powershell
Get-AuthenticodeSignature .\target\dist\client-agent-*.exe, .\target\app-image\client-agent\client-agent.exe, .\target\dist\trust\trust-shared-ca.ps1 |
    Format-List Path, Status, StatusMessage, SignerCertificate, TimeStamperCertificate

& "C:\Program Files (x86)\Windows Kits\10\bin\10.0.26100.0\x64\signtool.exe" verify /pa .\target\dist\client-agent-*.exe

jarsigner -verify .\target\client-agent-*.jar
```
At runtime, hardened builds (`-Dqms.security.anti-debug.enabled=true` + `-Dqms.security.code-sign.required=true`) also execute `RuntimeIntegrityGuard.verifySignedJar(...)` during `MyGuiApp.main()` and `ClientAgentApplication.main()`, blocking unsigned, modified, or differently signed JARs before Spring or Swing starts.

---

## 4. Runtime Guard & Workstation Hardening Notes
- **Anti-Debug Verification:** Launching the hardened JAR/EXE with `-agentlib:jdwp=...` alongside `-Dqms.security.anti-debug.enabled=true` (default in the hardened `jpackage` installer) terminates immediately before initializing Spring or UI frames with `IllegalStateException`.
- **ReTrace De-obfuscation:** Keep `target/proguard-archive/<timestamp>/client-agent-mapping.txt` private per release tag and use ProGuard `ReTrace` when translating `Unknown Source` stack frames.
- **Workstation ACLs:** Install under `C:\Program Files\client-agent\` with standard Windows NTFS permissions so non-admin operator accounts have Read & Execute access only and cannot modify `app/` binaries or `.cfg` launch files.
- **USB / HID & Tray Operation:** `hid4java`, `jSerialComm`, and `JNativeHook` unpack native libraries at runtime; if Windows Defender Application Control (WDAC) / AppLocker allowlisting is used in enterprise deployments, allowlist the publisher's Authenticode certificate and native unpack paths accordingly.
