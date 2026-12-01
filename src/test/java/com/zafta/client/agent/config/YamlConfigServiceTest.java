package com.zafta.client.agent.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class YamlConfigServiceTest {

    @Test
    void loadsAndSavesApplicationYamlWithoutDocumentStartMarker(@TempDir Path tempDir) throws Exception {
        Path yamlFile = tempDir.resolve("application.yml");
        Files.writeString(yamlFile, """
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
                """);

        YamlConfigService service = new YamlConfigService(yamlFile.toFile());

        ApplicationSettings initial = service.load();
        assertThat(initial).isNotNull();
        assertThat(initial.getCounterId()).isEqualTo("1");
        assertThat(initial.getServerUrl()).isEqualTo("http://localhost:6600");

        service.save("7", "http://192.168.1.50:6600");

        String written = Files.readString(yamlFile);
        assertThat(written).doesNotStartWith("---");

        ApplicationSettings reloaded = service.load();
        assertThat(reloaded).isNotNull();
        assertThat(reloaded.getCounterId()).isEqualTo("7");
        assertThat(reloaded.getServerUrl()).isEqualTo("http://192.168.1.50:6600");
    }
}
