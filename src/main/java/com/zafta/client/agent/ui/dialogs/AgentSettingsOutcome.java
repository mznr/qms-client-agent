package com.zafta.client.agent.ui.dialogs;

/**
 * Evaluates the post-save UX action required after persisting {@code ConfigDialog} settings.
 */
public enum AgentSettingsOutcome {
    NO_CHANGES,
    LIVE_RELOAD_APPLIED,
    RESTART_REQUIRED;

    public static AgentSettingsOutcome evaluate(
            boolean counterIdChanged,
            boolean serverUrlChanged,
            boolean credentialsUpdated,
            boolean liveReloadApplied,
            boolean priorRestartPending) {
        if (priorRestartPending || counterIdChanged) {
            return RESTART_REQUIRED;
        }
        boolean anyChange = serverUrlChanged || credentialsUpdated;
        if (!anyChange) {
            return NO_CHANGES;
        }
        return liveReloadApplied ? LIVE_RELOAD_APPLIED : RESTART_REQUIRED;
    }
}
