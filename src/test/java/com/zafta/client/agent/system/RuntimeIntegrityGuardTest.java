package com.zafta.client.agent.system;

import org.junit.jupiter.api.Test;

import java.util.List;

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
}
