# Client-Agent Hardened Build and Release Manual

## 1. Purpose and Threat Model
This manual documents the multi-layer anti-reverse-engineering hardening pipeline implemented in **client-agent** (`Zafta QMS Agent`).  
Because `client-agent` installs directly on teller/operator workstations (which carry lower physical/OS trust than backend servers), the build strips compiler debug metadata, obfuscates internal desktop/protocol/HID classes with ProGuard, bundles a stripped `jlink` JRE without debugger/attach modules, locks JVM flags via `jpackage`, and rejects debugger/instrumentation agents at startup.

---

## 2. Layer-by-Layer Architecture

| Layer | Protection Mechanism | Implementation Artifact | Lifecycle / Timing |
| --- | --- | --- | --- |
| **Layer 1: Packaging & Installer Hygiene** | Excludes `config/proguard/**` rules from installer `config/` resources; keeps clean separation between internal logic and externalized `config/application.yml`. | `pom.xml` (`copy-config-to-jpackage-input`) | Maven `package` phase |
| **Layer 2: Compiler Debug Stripping** | Compiles classes with `javac -g:none` (`<debug>false</debug>`) to strip line numbers and local variable names while preserving `MethodParameters` (`<parameters>true</parameters>`) for Spring MVC parameter binding. | `pom.xml` (`-Phardened` profile -> `maven-compiler-plugin`) | Maven `compile` phase |
| **Layer 3: ProGuard Bytecode Obfuscation** | Repackages internal services, HID/serial/display logic, Swing UI components, and helpers into `com.zafta.client.agent.o`; strips `SourceFile`/`LineNumberTable`/`LocalVariableTable`; replaces `SourceFile` with `ProGuard`; preserves models, YAML POJOs (`config/pojos/**`, `ApplicationSettings`), interfaces, Feign contracts, MVC controllers, and Spring bean class names. | `config/proguard/proguard-client-agent.pro`, `pom.xml` (`proguard-maven-plugin` `2.7.0` + `proguard-base` `7.6.1`) | Maven `prepare-package` phase (before `spring-boot:repackage`) |
| **Layer 4: Custom Stripped JRE & Anti-Attach Launcher** | Builds a compressed minimal runtime via `jlink` (`--strip-debug --no-header-files --no-man-pages --compress=zip-6`) omitting `jdk.jdwp.agent`, `jdk.jdi`, and `jdk.attach`; packages `.exe` with `-XX:+DisableAttachMechanism`, `-XX:-HeapDumpOnOutOfMemoryError`, `-Dcom.sun.management.jmxremote=false`, and `-Dqms.security.anti-debug.enabled=true`. | `pom.xml` (`exec-maven-plugin` `jlink` + `jpackage-maven-plugin` `1.8.0`) | Maven `prepare-package` (`jlink`) & `package` (`jpackage`) phases |
| **Layer 5: Runtime Self-Protection & Release Verification** | `RuntimeIntegrityGuard` rejects JDWP (`-agentlib:jdwp`, `-Xrunjdwp`, `-Xdebug`) and arbitrary `-javaagent:` flags in `MyGuiApp.main()` / `ClientAgentApplication.main()` when enabled; `deploy/harden-release.ps1` verifies obfuscated classes & stripped tables, archives mappings privately, emits `SHA256SUMS`, and supports Authenticode signing. | `RuntimeIntegrityGuard.java`, `MyGuiApp.java`, `ClientAgentApplication.java`, `deploy/harden-release.ps1` | Runtime bootstrap (`main()`) & Post-build release verification |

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

**Execution Flow Inside `mvn clean package -Phardened -DskipTests`:**
1. `compile`: Compiles `60` Java sources with `<debug>false</debug>` (`-g:none`) and `<parameters>true</parameters>`.
2. `prepare-package` (`exec-maven-plugin`): Moves un-obfuscated classes to `target\classes-raw` and builds `target\custom-jre` via `jlink.exe`.
3. `prepare-package` (`proguard-maven-plugin`): Applies `config/proguard/proguard-client-agent.pro` to `target\classes-raw` -> `target\classes` and writes `target\proguard-mapping\client-agent-mapping.txt`.
4. `package` (`maven-jar-plugin` + `spring-boot:repackage`): Builds executable `target\client-agent-<version>.jar` containing obfuscated bytecode.
5. `package` (`jpackage`): Bundles `target\dist\client-agent-<version>.exe` with `target\custom-jre` and hardened JVM launch flags.

### 3.3 Post-Build Verification, Mapping Archive, Checksums & Signing
```powershell
# Verify obfuscation, archive mapping privately, and write target/dist/SHA256SUMS
powershell -NoProfile -ExecutionPolicy Bypass -File .\deploy\harden-release.ps1

# Optional: sign target/dist/client-agent-<version>.exe via installed certificate thumbprint
powershell -NoProfile -ExecutionPolicy Bypass -File .\deploy\harden-release.ps1 -SigningCertThumbprint "<CERT_SHA1_THUMBPRINT>"

# Or sign directly from an exported .pfx file (without installing permanently into the Windows cert store)
powershell -NoProfile -ExecutionPolicy Bypass -File .\deploy\harden-release.ps1 -PfxPath "C:\secure\zafta-codesign.pfx" -PfxPassword "<PFX_PASSWORD>"
```

What `deploy/harden-release.ps1` enforces:
- Confirms `BOOT-INF/classes/com/zafta/client/agent/o/*.class` exists in the fat JAR.
- Runs `javap -v` on a sample obfuscated class and fails if `LineNumberTable` or `LocalVariableTable` is present.
- Fails if mapping files entered `target/dist/`.
- Copies `client-agent-mapping.txt` and `client-agent-seeds.txt` to `target/proguard-archive/<timestamp>/`.
- Optionally signs the installer EXE with Windows Kits `signtool.exe` (`/fd SHA256`, auto-detecting `Cert:\CurrentUser\My` vs `Cert:\LocalMachine\My` or `/f <pfx>`).
- Emits `target/dist/SHA256SUMS` (re-computed *after* signing).

---

### 3.4 Windows Authenticode Code Signing Guide (Where `<CERT_SHA1_THUMBPRINT>` Comes From)

**What is `<CERT_SHA1_THUMBPRINT>`?**  
It is the **40-character hexadecimal SHA-1 hash** that uniquely identifies a **Windows Code Signing X.509 certificate** (with Enhanced Key Usage **`1.3.6.1.5.5.7.3.3` / Code Signing** and an accessible **private key** `HasPrivateKey = True`) in `Cert:\CurrentUser\My` or `Cert:\LocalMachine\My`.  
> **Note:** TLS / `Server Authentication` certificates **cannot** be used for Authenticode code signing—the certificate must carry the **Code Signing (`1.3.6.1.5.5.7.3.3`)** EKU.

#### Step 1: Check for an Existing Code Signing Certificate on This PC
```powershell
Get-ChildItem Cert:\CurrentUser\My, Cert:\LocalMachine\My -CodeSigningCert |
    Format-List Subject, Issuer, Thumbprint, NotAfter, HasPrivateKey, PSParentPath
```
Or inspect via `certmgr.msc` / `certlm.msc` -> **Personal -> Certificates** -> **Details** tab -> **Thumbprint**.

#### Step 2: Obtain / Create a Code Signing Certificate (If None Exists Yet)
1. **Option A — Corporate / Internal PKI (`ZAFTA-ROOT-CA` / Active Directory CA) *(Recommended for Teller Workstations)*:**  
   Issue a **Code Signing** certificate (`.pfx`) from your internal corporate CA (`ZAFTA-ROOT-CA`) or a public Trusted CA (DigiCert/Sectigo). Pass `-PfxPath` directly or import the `.pfx` into **Current User -> Personal** and pass its 40-char `Thumbprint` to `-SigningCertThumbprint`. Domain-joined or CA-trusted teller PCs will automatically trust signed `client-agent` installers.
2. **Option B — Internal Self-Signed Code Signing Certificate *(For Lab Testing or Closed Branch Networks)*:**  
   Generate a 5-year Code Signing certificate in PowerShell:
   ```powershell
   $cert = New-SelfSignedCertificate `
       -Type CodeSigningCert `
       -Subject "CN=Zafta QMS Code Signing, O=Zafta" `
       -FriendlyName "Zafta QMS Code Signing" `
       -CertStoreLocation "Cert:\CurrentUser\My" `
       -NotAfter (Get-Date).AddYears(5)

   $cert.Thumbprint
   ```
   Export **only the public `.cer` file** (keep the private key in the build store / vault!) and trust it on target teller workstations:
   ```powershell
   # On build machine:
   Export-Certificate -Cert $cert -FilePath .\Zafta-QMS-CodeSigning.cer

   # On target teller PCs (elevated PowerShell):
   Import-Certificate -FilePath .\Zafta-QMS-CodeSigning.cer -CertStoreLocation Cert:\LocalMachine\Root
   Import-Certificate -FilePath .\Zafta-QMS-CodeSigning.cer -CertStoreLocation Cert:\LocalMachine\TrustedPublisher
   ```

#### Step 3: Sign & Verify `client-agent-<version>.exe`
- **Online build machine (with RFC 3161 timestamp):**
  ```powershell
  powershell -NoProfile -ExecutionPolicy Bypass -File .\deploy\harden-release.ps1 `
      -SigningCertThumbprint "YOUR_40_CHAR_THUMBPRINT"
  ```
- **Offline / Air-gapped build machine (no timestamp server):**
  ```powershell
  powershell -NoProfile -ExecutionPolicy Bypass -File .\deploy\harden-release.ps1 `
      -SigningCertThumbprint "YOUR_40_CHAR_THUMBPRINT" `
      -TimestampUrl ""
  ```
- **Verify the signature:**
  ```powershell
  Get-AuthenticodeSignature .\target\dist\client-agent-*.exe | Format-List Status, StatusMessage, SignerCertificate, TimeStamperCertificate
  ```

---

## 4. Runtime Guard & Workstation Hardening Notes
- **Anti-Debug Verification:** Launching the hardened JAR/EXE with `-agentlib:jdwp=...` alongside `-Dqms.security.anti-debug.enabled=true` (default in the hardened `jpackage` installer) terminates immediately before initializing Spring or UI frames with `IllegalStateException`.
- **ReTrace De-obfuscation:** Keep `target/proguard-archive/<timestamp>/client-agent-mapping.txt` private per release tag and use ProGuard `ReTrace` when translating `Unknown Source` stack frames.
- **Workstation ACLs:** Install under `C:\Program Files\client-agent\` with standard Windows NTFS permissions so non-admin operator accounts have Read & Execute access only and cannot modify `app/` binaries or `.cfg` launch files.
- **USB / HID & Tray Operation:** `hid4java`, `jSerialComm`, and `JNativeHook` unpack native libraries at runtime; if Windows Defender Application Control (WDAC) / AppLocker allowlisting is used in enterprise deployments, allowlist the publisher's Authenticode certificate and native unpack paths accordingly.
