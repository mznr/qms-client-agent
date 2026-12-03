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

# Optional: sign target/dist/client-agent-<version>.exe with Authenticode certificate
powershell -NoProfile -ExecutionPolicy Bypass -File .\deploy\harden-release.ps1 -SigningCertThumbprint "<CERT_SHA1_THUMBPRINT>"
```

What `deploy/harden-release.ps1` enforces:
- Confirms `BOOT-INF/classes/com/zafta/client/agent/o/*.class` exists in the fat JAR.
- Runs `javap -v` on a sample obfuscated class and fails if `LineNumberTable` or `LocalVariableTable` is present.
- Fails if mapping files entered `target/dist/`.
- Copies `client-agent-mapping.txt` and `client-agent-seeds.txt` to `target/proguard-archive/<timestamp>/`.
- Optionally signs the installer EXE with `signtool.exe` (`/fd SHA256`).
- Emits `target/dist/SHA256SUMS`.

---

## 4. Runtime Guard & Workstation Hardening Notes
- **Anti-Debug Verification:** Launching the hardened JAR/EXE with `-agentlib:jdwp=...` alongside `-Dqms.security.anti-debug.enabled=true` (default in the hardened `jpackage` installer) terminates immediately before initializing Spring or UI frames with `IllegalStateException`.
- **ReTrace De-obfuscation:** Keep `target/proguard-archive/<timestamp>/client-agent-mapping.txt` private per release tag and use ProGuard `ReTrace` when translating `Unknown Source` stack frames.
- **Workstation ACLs:** Install under `C:\Program Files\client-agent\` with standard Windows NTFS permissions so non-admin operator accounts have Read & Execute access only and cannot modify `app/` binaries or `.cfg` launch files.
- **USB / HID & Tray Operation:** `hid4java`, `jSerialComm`, and `JNativeHook` unpack native libraries at runtime; if Windows Defender Application Control (WDAC) / AppLocker allowlisting is used in enterprise deployments, allowlist the publisher's Authenticode certificate and native unpack paths accordingly.
