package com.zafta.client.agent.system;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RuntimeIntegrityGuardTest {

    @Test
    void rejectsJdwpAndJavaAgentWhenEnabledAndAllowsStandardFlags() {
        assertThatCode(() -> RuntimeIntegrityGuard.verifyRuntimeArguments(
                List.of("-Dfile.encoding=UTF-8", "-XX:+DisableAttachMechanism"), true))
                .doesNotThrowAnyException();

        assertThatThrownBy(() -> RuntimeIntegrityGuard.verifyRuntimeArguments(
                List.of("-agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=5005"), true))
                .isInstanceOf(IllegalStateException.class);

        assertThatThrownBy(() -> RuntimeIntegrityGuard.verifyRuntimeArguments(
                List.of("-javaagent:C:\\tools\\arthas-agent.jar"), true))
                .isInstanceOf(IllegalStateException.class);

        // Disabled mode allows IDE debugger / test runners cleanly
        assertThatCode(() -> RuntimeIntegrityGuard.verifyRuntimeArguments(
                List.of("-agentlib:jdwp=transport=dt_socket"), false))
                .doesNotThrowAnyException();
    }

    @Test
    void resolveCodeSourceJarPathHandlesStandardAndSpringBootNestedUrls() throws Exception {
        Path direct = RuntimeIntegrityGuard.resolveCodeSourceJarPath(new URL("file:/C:/app/client-agent.jar"));
        assertThat(direct).isNotNull();
        assertThat(direct.getFileName().toString()).isEqualTo("client-agent.jar");

        Path boot3Nested = RuntimeIntegrityGuard.resolveCodeSourceJarPath(
                new URL(null, "jar:nested:/C:/app/client-agent-1.1.jar!/!BOOT-INF/classes!/", new java.net.URLStreamHandler() {
                    @Override
                    protected java.net.URLConnection openConnection(URL u) {
                        return null;
                    }
                }));
        assertThat(boot3Nested).isNotNull();
        assertThat(boot3Nested.getFileName().toString()).isEqualTo("client-agent-1.1.jar");

        Path boot4SlashBang = RuntimeIntegrityGuard.resolveCodeSourceJarPath(
                new URL(null, "nested:/C:/app/client-agent-1.3.4.jar/!BOOT-INF/classes/", new java.net.URLStreamHandler() {
                    @Override
                    protected java.net.URLConnection openConnection(URL u) {
                        return null;
                    }
                }));
        assertThat(boot4SlashBang).isNotNull();
        assertThat(boot4SlashBang.getFileName().toString()).isEqualTo("client-agent-1.3.4.jar");

        assertThat(RuntimeIntegrityGuard.resolveCodeSourceJarPath(new URL("file:/C:/repo/target/classes/"))).isNull();
    }

    @Test
    void signedJarVerificationAcceptsValidPinAndRejectsUnsignedWrongSignerAndTamperedJar(@TempDir Path tempDir)
            throws Exception {
        Path validJar = tempDir.resolve("agent-valid.jar");
        createSampleJar(validJar, "BOOT-INF/classes/Agent.class", "original-agent".getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> RuntimeIntegrityGuard.verifySignedJar(validJar, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("unsigned");

        Path ks1 = tempDir.resolve("signer.p12");
        String sha256 = generateKeyPairAndSignJar(ks1, "test1pass", "alias1", validJar);

        assertThatCode(() -> RuntimeIntegrityGuard.verifySignedJar(validJar, sha256))
                .doesNotThrowAnyException();

        assertThatThrownBy(() -> RuntimeIntegrityGuard.verifySignedJar(
                validJar, "FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFF"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("does not match");

        Path tamperedJar = tempDir.resolve("agent-tampered.jar");
        rewriteJarEntry(validJar, tamperedJar, "BOOT-INF/classes/Agent.class", "tampered-agent".getBytes(StandardCharsets.UTF_8));
        assertThatThrownBy(() -> RuntimeIntegrityGuard.verifySignedJar(tamperedJar, sha256))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("tampered");
    }

    @Test
    void metadataLoaderReadsPinnedFingerprint() {
        byte[] props = ("codesign.enforced=true\nexpected.signer.sha256=12:34:56\n").getBytes(StandardCharsets.UTF_8);
        ClassLoader cl = new ClassLoader(ClassLoader.getSystemClassLoader()) {
            @Override
            public java.io.InputStream getResourceAsStream(String name) {
                return RuntimeIntegrityGuard.CODESIGN_METADATA_RESOURCE.equals(name)
                        ? new ByteArrayInputStream(props)
                        : null;
            }
        };
        RuntimeIntegrityGuard.MetadataExpectation meta = RuntimeIntegrityGuard.loadCodeSignMetadata(cl);
        assertThat(meta.enforced).isTrue();
        assertThat(meta.expectedSignerSha256).isEqualTo("123456");
    }

    private static void createSampleJar(Path targetJar, String entryName, byte[] content) throws Exception {
        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(targetJar))) {
            jos.putNextEntry(new JarEntry(entryName));
            jos.write(content);
            jos.closeEntry();
        }
    }

    private static String generateKeyPairAndSignJar(Path keystore, String password, String alias, Path jarPath)
            throws Exception {
        Path binDir = Path.of(System.getProperty("java.home"), "bin");
        String exeSuffix = System.getProperty("os.name").toLowerCase().contains("win") ? ".exe" : "";
        Path keytool = binDir.resolve("keytool" + exeSuffix);
        Path jarsigner = binDir.resolve("jarsigner" + exeSuffix);

        runTool(List.of(
                keytool.toString(), "-genkeypair", "-alias", alias, "-keyalg", "RSA", "-keysize", "2048",
                "-sigalg", "SHA256withRSA", "-validity", "365", "-dname", "CN=Test Agent Sign, O=Zafta",
                "-keystore", keystore.toString(), "-storetype", "PKCS12", "-storepass", password, "-keypass", password
        ));
        runTool(List.of(
                jarsigner.toString(), "-keystore", keystore.toString(), "-storetype", "PKCS12",
                "-storepass", password, "-digestalg", "SHA-256", "-sigalg", "SHA256withRSA",
                jarPath.toString(), alias
        ));

        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (var is = Files.newInputStream(keystore)) {
            ks.load(is, password.toCharArray());
        }
        return RuntimeIntegrityGuard.computeSha256Hex(ks.getCertificate(alias));
    }

    private static void rewriteJarEntry(Path sourceJar, Path destJar, String entryToReplace, byte[] newBytes)
            throws Exception {
        try (JarFile src = new JarFile(sourceJar.toFile(), false);
             JarOutputStream out = new JarOutputStream(Files.newOutputStream(destJar))) {
            var entries = src.entries();
            while (entries.hasMoreElements()) {
                JarEntry e = entries.nextElement();
                out.putNextEntry(new JarEntry(e.getName()));
                if (entryToReplace.equals(e.getName())) {
                    out.write(newBytes);
                }
                else {
                    try (var is = src.getInputStream(e)) {
                        ByteArrayOutputStream baos = new ByteArrayOutputStream();
                        is.transferTo(baos);
                        out.write(baos.toByteArray());
                    }
                }
                out.closeEntry();
            }
        }
    }

    @Test
    void hardenedLauncherOmitsJmxRemoteAndResolvesUserWritableLockAndLogPaths(@TempDir Path tempDir) throws Exception {
        String hardenScript = Files.readString(Path.of("deploy", "harden-release.ps1"), StandardCharsets.UTF_8);
        assertThat(hardenScript).doesNotContain("-Dcom.sun.management.jmxremote");

        Path lockPath = SingleInstanceLock.resolveLockFilePath();
        assertThat(lockPath.getFileName().toString()).isEqualTo("app.lock");
        assertThat(lockPath.toString()).contains("Zafta").contains("client-agent");

        String previousLogPath = System.getProperty("LOG_PATH");
        try {
            System.clearProperty("LOG_PATH");
            Path missingDir = tempDir.resolve("nonexistent-readonly-dir");
            Path fallbackLogs = tempDir.resolve("fallback-logs");
            SingleInstanceLock.configureWritableLogPath(missingDir, fallbackLogs);
            assertThat(System.getProperty("LOG_PATH")).isEqualTo(fallbackLogs.toAbsolutePath().toString());
            assertThat(Files.isDirectory(fallbackLogs)).isTrue();
        } finally {
            if (previousLogPath == null) {
                System.clearProperty("LOG_PATH");
            } else {
                System.setProperty("LOG_PATH", previousLogPath);
            }
        }
    }

    private static void runTool(List<String> command) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(new ArrayList<>(command));
        pb.redirectErrorStream(true);
        Process p = pb.start();
        String output = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exit = p.waitFor();
        if (exit != 0) {
            throw new IllegalStateException("Command failed (" + exit + "): " + String.join(" ", command) + "\n" + output);
        }
    }
}
