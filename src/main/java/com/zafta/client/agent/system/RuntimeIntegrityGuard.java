package com.zafta.client.agent.system;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.lang.management.ManagementFactory;
import java.net.URI;
import java.net.URL;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSigner;
import java.security.CodeSource;
import java.security.MessageDigest;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.Enumeration;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Blocks unauthorized JVM debugger (JDWP/Xdebug), agent (-javaagent) flags, and
 * tampered/unsigned JAR binaries when running hardened production client-agent distributions.
 */
@Component
public class RuntimeIntegrityGuard {

    private static final Logger LOGGER = LoggerFactory.getLogger(RuntimeIntegrityGuard.class);
    public static final String PROPERTY_ANTI_DEBUG_ENABLED = "qms.security.anti-debug.enabled";
    public static final String PROPERTY_CODESIGN_REQUIRED = "qms.security.code-sign.required";
    public static final String CODESIGN_METADATA_RESOURCE = "META-INF/zafta-codesign.properties";

    @Value("${qms.security.anti-debug.enabled:false}")
    private boolean antiDebugEnabled;

    @PostConstruct
    public void validateOnSpringStartup() {
        if (antiDebugEnabled) {
            verifyRuntimeArguments(ManagementFactory.getRuntimeMXBean().getInputArguments(), true);
            verifyCurrentCodeSourceIfHardened(true);
        }
    }

    public static void enforceOnBootstrap() {
        boolean flagEnabled = Boolean.getBoolean(PROPERTY_ANTI_DEBUG_ENABLED)
                || "true".equalsIgnoreCase(System.getenv("ZAFTA_ANTI_DEBUG_ENABLED"));
        if (flagEnabled) {
            verifyRuntimeArguments(ManagementFactory.getRuntimeMXBean().getInputArguments(), true);
            verifyCurrentCodeSourceIfHardened(true);
        }
    }

    public static void verifyRuntimeArguments(List<String> inputArguments, boolean enabled) {
        if (!enabled || inputArguments == null) {
            return;
        }
        for (String arg : inputArguments) {
            if (arg == null) {
                continue;
            }
            String lower = arg.trim().toLowerCase(Locale.ROOT);
            if (lower.startsWith("-agentlib:jdwp")
                    || lower.startsWith("-xrunjdwp")
                    || "-xdebug".equals(lower)
                    || lower.startsWith("-javaagent:")) {
                LOGGER.error("Blocked client-agent startup due to prohibited JVM diagnostic argument");
                throw new IllegalStateException(
                        "Debugger or instrumentation agent flags are prohibited in hardened runtime mode.");
            }
        }
    }

    public static void verifyCurrentCodeSourceIfHardened(boolean enabled) {
        if (!enabled) {
            return;
        }
        CodeSource codeSource = RuntimeIntegrityGuard.class.getProtectionDomain().getCodeSource();
        if (codeSource == null || codeSource.getLocation() == null) {
            return;
        }
        Path jarPath = resolveCodeSourceJarPath(codeSource.getLocation());
        if (jarPath == null || !Files.isRegularFile(jarPath)) {
            return;
        }
        MetadataExpectation expectation = loadCodeSignMetadata(RuntimeIntegrityGuard.class.getClassLoader());
        boolean requiredByJvm = Boolean.getBoolean(PROPERTY_CODESIGN_REQUIRED);
        if (!requiredByJvm && !expectation.enforced) {
            return;
        }
        if (requiredByJvm && expectation.expectedSignerSha256 == null) {
            LOGGER.error("Blocked startup: code-signing required by hardened launcher but metadata is missing.");
            throw new IllegalStateException("Pinned code-signing metadata is missing from hardened JAR.");
        }
        verifySignedJar(jarPath, expectation.expectedSignerSha256);
    }

    static MetadataExpectation loadCodeSignMetadata(ClassLoader classLoader) {
        if (classLoader == null) {
            return new MetadataExpectation(false, null);
        }
        try (InputStream is = classLoader.getResourceAsStream(CODESIGN_METADATA_RESOURCE)) {
            if (is == null) {
                return new MetadataExpectation(false, null);
            }
            Properties props = new Properties();
            props.load(is);
            boolean enforced = Boolean.parseBoolean(props.getProperty("codesign.enforced", "false").trim());
            String expectedSha256 = normalizeSha256(props.getProperty("expected.signer.sha256"));
            return new MetadataExpectation(enforced, expectedSha256);
        }
        catch (IOException ex) {
            throw new IllegalStateException("Failed to read bundled code-signing verification metadata.", ex);
        }
    }

    public static void verifySignedJar(Path jarPath, String expectedSignerSha256) {
        if (jarPath == null || !Files.isRegularFile(jarPath)) {
            throw new IllegalStateException("Application JAR file could not be located for integrity verification.");
        }
        String normalizedExpected = normalizeSha256(expectedSignerSha256);
        boolean sawSignedEntry = false;
        String observedSignerSha256 = null;
        byte[] buffer = new byte[8192];

        try (JarFile jarFile = new JarFile(jarPath.toFile(), true)) {
            Enumeration<JarEntry> entries = jarFile.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                if (entry.isDirectory()) {
                    continue;
                }
                String entryName = entry.getName();
                try (InputStream entryStream = jarFile.getInputStream(entry)) {
                    while (entryStream.read(buffer) != -1) {
                        // Draining the entry triggers JarFile digest & signature verification.
                    }
                }
                if (isSignatureMetadataEntry(entryName)) {
                    continue;
                }
                CodeSigner[] signers = entry.getCodeSigners();
                if (signers == null || signers.length == 0) {
                    LOGGER.error("Blocked startup: unsigned or stripped JAR entry '{}'", entryName);
                    throw new IllegalStateException(
                            "Application JAR integrity verification failed: unsigned entry '" + entryName + "'.");
                }
                String entryLeafSha256 = extractMatchingSignerSha256(signers, normalizedExpected);
                if (entryLeafSha256 == null) {
                    LOGGER.error("Blocked startup: untrusted signer certificate on JAR entry '{}'", entryName);
                    throw new IllegalStateException(
                            "Application JAR signer certificate does not match trusted Zafta release key.");
                }
                observedSignerSha256 = entryLeafSha256;
                sawSignedEntry = true;
            }
        }
        catch (SecurityException ex) {
            LOGGER.error("Blocked startup: JAR cryptographic signature verification failed for '{}'", jarPath, ex);
            throw new IllegalStateException("Application JAR signature validation failed (tampered artifact).", ex);
        }
        catch (IOException ex) {
            LOGGER.error("Blocked startup: unable to inspect application JAR '{}'", jarPath, ex);
            throw new IllegalStateException("Unable to inspect application JAR for integrity verification.", ex);
        }

        if (!sawSignedEntry) {
            throw new IllegalStateException("Application JAR contains no signed code entries.");
        }
        if (normalizedExpected != null && !normalizedExpected.equals(observedSignerSha256)) {
            throw new IllegalStateException("Application JAR signer fingerprint mismatch.");
        }
    }

    public static Path resolveCodeSourceJarPath(URL location) {
        if (location == null) {
            return null;
        }
        String raw = location.toString();
        if (raw.startsWith("jar:")) {
            raw = raw.substring("jar:".length());
        }
        int bangSlash = raw.indexOf("!/");
        int slashBang = raw.indexOf("/!");
        int cutIndex = (bangSlash >= 0 && slashBang >= 0)
                ? Math.min(bangSlash, slashBang)
                : Math.max(bangSlash, slashBang);
        if (cutIndex >= 0) {
            raw = raw.substring(0, cutIndex);
        }
        if (raw.startsWith("nested:")) {
            raw = "file:" + raw.substring("nested:".length());
        }
        if (!raw.startsWith("file:")) {
            return null;
        }
        try {
            Path path = Path.of(URI.create(raw));
            String fileName = path.getFileName() != null ? path.getFileName().toString().toLowerCase(Locale.ROOT) : "";
            return fileName.endsWith(".jar") ? path : null;
        }
        catch (IllegalArgumentException ex) {
            String decoded = URLDecoder.decode(raw.substring("file:".length()), StandardCharsets.UTF_8);
            if (decoded.length() >= 3 && decoded.charAt(0) == '/' && decoded.charAt(2) == ':') {
                decoded = decoded.substring(1);
            }
            Path fallback = Path.of(decoded);
            String fileName = fallback.getFileName() != null ? fallback.getFileName().toString().toLowerCase(Locale.ROOT) : "";
            return fileName.endsWith(".jar") ? fallback : null;
        }
    }

    public static String computeSha256Hex(Certificate certificate) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] encoded = certificate.getEncoded();
            return HexFormat.of().withUpperCase().formatHex(digest.digest(encoded));
        }
        catch (Exception ex) {
            throw new IllegalStateException("Failed to compute certificate SHA-256 fingerprint.", ex);
        }
    }

    private static String extractMatchingSignerSha256(CodeSigner[] signers, String expectedSha256) {
        for (CodeSigner signer : signers) {
            if (signer == null || signer.getSignerCertPath() == null) {
                continue;
            }
            List<? extends Certificate> certs = signer.getSignerCertPath().getCertificates();
            if (certs == null || certs.isEmpty()) {
                continue;
            }
            Certificate leaf = certs.get(0);
            if (!(leaf instanceof X509Certificate)) {
                continue;
            }
            String leafSha256 = computeSha256Hex(leaf);
            if (expectedSha256 == null || expectedSha256.equals(leafSha256)) {
                return leafSha256;
            }
        }
        return null;
    }

    private static boolean isSignatureMetadataEntry(String entryName) {
        if (entryName == null) {
            return false;
        }
        String upper = entryName.toUpperCase(Locale.ROOT);
        if (!upper.startsWith("META-INF/")) {
            return false;
        }
        String remainder = upper.substring("META-INF/".length());
        if (remainder.contains("/")) {
            return false;
        }
        return "MANIFEST.MF".equals(remainder)
                || remainder.endsWith(".SF")
                || remainder.endsWith(".RSA")
                || remainder.endsWith(".DSA")
                || remainder.endsWith(".EC")
                || remainder.startsWith("SIG-");
    }

    private static String normalizeSha256(String value) {
        if (value == null) {
            return null;
        }
        String clean = value.replace(":", "").replace(" ", "").trim().toUpperCase(Locale.ROOT);
        return clean.isEmpty() ? null : clean;
    }

    static final class MetadataExpectation {
        final boolean enforced;
        final String expectedSignerSha256;

        MetadataExpectation(boolean enforced, String expectedSignerSha256) {
            this.enforced = enforced;
            this.expectedSignerSha256 = expectedSignerSha256;
        }
    }
}
