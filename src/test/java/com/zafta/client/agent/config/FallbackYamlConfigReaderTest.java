package com.zafta.client.agent.config;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class FallbackYamlConfigReaderTest {

    @Test
    void loadsReadOnlyFallbackDefaultsFromApplicationYaml() {
        FallbackYamlConfigReader reader = new FallbackYamlConfigReader();

        ApplicationSettings defaults = reader.load();

        assertThat(defaults).isNotNull();
        assertThat(defaults.getCounterId()).isEqualTo("1");
        assertThat(defaults.getServerUrl()).isEqualTo("http://localhost:6600");
    }
}
