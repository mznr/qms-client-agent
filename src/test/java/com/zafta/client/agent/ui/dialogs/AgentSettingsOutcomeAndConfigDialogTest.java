package com.zafta.client.agent.ui.dialogs;

import com.zafta.client.agent.config.AgentCredentialVaultService;
import com.zafta.client.agent.config.DpapiCredentialProtector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AgentSettingsOutcomeAndConfigDialogTest {

    @Test
    void evaluate_coversCounterIdRestartLiveReloadInactiveContextAndStickyPending() {
        assertThat(AgentSettingsOutcome.evaluate(false, false, false, true, false))
                .isEqualTo(AgentSettingsOutcome.NO_CHANGES);

        assertThat(AgentSettingsOutcome.evaluate(true, false, false, true, false))
                .isEqualTo(AgentSettingsOutcome.RESTART_REQUIRED);

        assertThat(AgentSettingsOutcome.evaluate(false, true, false, true, false))
                .isEqualTo(AgentSettingsOutcome.LIVE_RELOAD_APPLIED);

        assertThat(AgentSettingsOutcome.evaluate(false, false, true, true, false))
                .isEqualTo(AgentSettingsOutcome.LIVE_RELOAD_APPLIED);

        // When context is inactive (liveReloadApplied = false), even serverUrl or credentials require restart
        assertThat(AgentSettingsOutcome.evaluate(false, true, false, false, false))
                .isEqualTo(AgentSettingsOutcome.RESTART_REQUIRED);
        assertThat(AgentSettingsOutcome.evaluate(false, false, true, false, false))
                .isEqualTo(AgentSettingsOutcome.RESTART_REQUIRED);

        // Sticky priorRestartPending stays RESTART_REQUIRED on subsequent live-reload saves
        assertThat(AgentSettingsOutcome.evaluate(false, true, false, true, true))
                .isEqualTo(AgentSettingsOutcome.RESTART_REQUIRED);
    }

    @Test
    void configDialog_displaysCounterIdRestartHintAndStickyPendingWarning(@TempDir Path tempDir) throws Exception {
        if (GraphicsEnvironment.isHeadless()) {
            return;
        }
        AgentCredentialVaultService vaultService = new AgentCredentialVaultService(
                new DpapiCredentialProtector(),
                tempDir.resolve("agent-vault.dpapi"),
                List.of(tempDir.resolve("agent-local.dpapi"))
        );

        SwingUtilities.invokeAndWait(() -> {
            ConfigDialog normal = new ConfigDialog(null, vaultService, false, s -> {});
            assertThat(hasLabelContaining(normal, "شناسه باجه (نیازمند ری‌استارت):")).isTrue();
            assertThat(hasLabelContaining(normal, "تغییرات قبلی هنوز با راه‌اندازی مجدد برنامه اعمال نشده‌اند")).isFalse();
            normal.dispose();

            ConfigDialog pending = new ConfigDialog(null, vaultService, true, s -> {});
            assertThat(hasLabelContaining(pending, "تغییرات قبلی هنوز با راه‌اندازی مجدد برنامه اعمال نشده‌اند")).isTrue();
            pending.dispose();
        });
    }

    private static boolean hasLabelContaining(Component root, String needle) {
        if (root instanceof JLabel label && label.getText() != null && label.getText().contains(needle)) {
            return true;
        }
        if (root instanceof Container container) {
            for (Component child : container.getComponents()) {
                if (hasLabelContaining(child, needle)) {
                    return true;
                }
            }
        }
        return false;
    }
}
