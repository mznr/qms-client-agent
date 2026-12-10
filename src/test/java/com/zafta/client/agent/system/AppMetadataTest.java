package com.zafta.client.agent.system;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AppMetadataTest {

    @Test
    void loadsBuildVersionFromPomBuildInfoAndExposesHardcodedMetadata() {
        assertThat(AppMetadata.APP_NAME).isEqualTo("QMS Client Agent");
        assertThat(AppMetadata.APP_DESCRIPTION).isEqualTo("Zafta QMS Client");

        String version = AppMetadata.getAppVersion();
        assertThat(version).isNotBlank();
        assertThat(version).isNotEqualTo("dev");
        assertThat(version).matches("\\d+\\.\\d+\\.\\d+.*");
    }
}
