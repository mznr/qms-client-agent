package com.zafta.client.agent.system;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.Path;

public final class SingleInstanceLock {

    private static final Logger LOGGER = LoggerFactory.getLogger(SingleInstanceLock.class);
    private static FileLock lock;
    private static RandomAccessFile lockFile;

    private SingleInstanceLock() {}

    public static Path resolveAppDataDir() {
        String localAppData = System.getenv("LOCALAPPDATA");
        Path baseDir = (localAppData != null && !localAppData.isBlank())
                ? Path.of(localAppData)
                : Path.of(System.getProperty("user.home", "."), "AppData", "Local");
        return baseDir.resolve("Zafta").resolve("client-agent");
    }

    public static Path resolveLockFilePath() {
        return resolveAppDataDir().resolve("app.lock");
    }

    public static void configureWritableLogPath() {
        configureWritableLogPath(Path.of("."), resolveAppDataDir().resolve("logs"));
    }

    public static void configureWritableLogPath(Path workingDir, Path fallbackLogsDir) {
        String prop = System.getProperty("LOG_PATH");
        String env = System.getenv("LOG_PATH");
        if ((prop != null && !prop.isBlank()) || (env != null && !env.isBlank())) {
            return;
        }
        if (isDirectoryWritable(workingDir)) {
            return;
        }
        try {
            Files.createDirectories(fallbackLogsDir);
            System.setProperty("LOG_PATH", fallbackLogsDir.toAbsolutePath().toString());
        } catch (IOException ignored) {
        }
    }

    private static boolean isDirectoryWritable(Path dir) {
        if (dir == null || !Files.isDirectory(dir)) {
            return false;
        }
        Path probe = null;
        try {
            probe = Files.createTempFile(dir, ".zafta-write-check-", ".tmp");
            return true;
        } catch (IOException | SecurityException ex) {
            return false;
        } finally {
            if (probe != null) {
                try {
                    Files.deleteIfExists(probe);
                } catch (IOException ignored) {
                }
            }
        }
    }

    public static boolean isAlreadyRunning() {
        try {
            Path lockPath = resolveLockFilePath();
            Path parent = lockPath.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            lockFile = new RandomAccessFile(lockPath.toFile(), "rw");
            lock = lockFile.getChannel().tryLock();
            return lock == null;
        } catch (IOException e) {
            LOGGER.error("Lock error", e);
            return true;
        }
    }

    public static void release() {
        try {
            if (lock != null) lock.release();
            if (lockFile != null) lockFile.close();
        } catch (IOException e) {
            LOGGER.error("Lock release error", e);
        }
    }
}
