package com.zafta.client.agent.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class YamlConfigServiceTest {

    @Test
    void loadsReadOnlyApplicationYamlFallbackDefaults(@TempDir Path tempDir) throws Exception {
        Path yamlFile = tempDir.resolve("application.yml");
        String originalContent = """
                server:
                  port: 6601
                zafta:
                  counter:
                    id: "1"
                    currentDisplayId: "1"
                    displayId: "1"
                qms:
                  server:
                    url: "http://localhost:6600"
                info:
                  app:
                    name: "QMS Client Agent"
                    version: "1.3.4"
                    description: "Zafta QMS Client"
                """;
        Files.writeString(yamlFile, originalContent);

        YamlConfigService service = new YamlConfigService(yamlFile.toFile());

        ApplicationSettings initial = service.load();
        assertThat(initial).isNotNull();
        assertThat(initial.getCounterId()).isEqualTo("1");
        assertThat(initial.getServerUrl()).isEqualTo("http://localhost:6600");
        assertThat(Files.readString(yamlFile)).isEqualTo(originalContent);
    }
}
