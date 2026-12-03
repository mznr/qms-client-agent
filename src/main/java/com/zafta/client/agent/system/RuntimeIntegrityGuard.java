package com.zafta.client.agent.system;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.lang.management.ManagementFactory;
import java.util.List;
import java.util.Locale;

/**
 * Blocks unauthorized JVM debugger (JDWP/Xdebug) and agent (-javaagent) flags
 * when running the hardened production client-agent distribution.
 */
@Component
public class RuntimeIntegrityGuard {

    private static final Logger LOGGER = LoggerFactory.getLogger(RuntimeIntegrityGuard.class);
    public static final String PROPERTY_ANTI_DEBUG_ENABLED = "qms.security.anti-debug.enabled";

    @Value("${qms.security.anti-debug.enabled:false}")
    private boolean antiDebugEnabled;

    @PostConstruct
    public void validateOnSpringStartup() {
        if (antiDebugEnabled) {
            verifyRuntimeArguments(ManagementFactory.getRuntimeMXBean().getInputArguments(), true);
        }
    }

    public static void enforceOnBootstrap() {
        boolean flagEnabled = Boolean.getBoolean(PROPERTY_ANTI_DEBUG_ENABLED)
                || "true".equalsIgnoreCase(System.getenv("ZAFTA_ANTI_DEBUG_ENABLED"));
        if (flagEnabled) {
            verifyRuntimeArguments(ManagementFactory.getRuntimeMXBean().getInputArguments(), true);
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
}
