package com.zafta.client.agent.config;

import com.zafta.client.agent.config.pojos.RootConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.dataformat.yaml.YAMLMapper;
import tools.jackson.dataformat.yaml.YAMLWriteFeature;

import java.io.File;

/**
 * Read-only loader for bootstrap fallback defaults from external {@code config/application.yml}.
 */
@Component
public class FallbackYamlConfigReader {

    private static final Logger LOGGER = LoggerFactory.getLogger(FallbackYamlConfigReader.class);

    private final ObjectMapper mapper =
            YAMLMapper.builder()
                    .disable(YAMLWriteFeature.WRITE_DOC_START_MARKER)
                    .build();

    public ApplicationSettings load() {
        try {
            File configFile = resolveConfigFile();
            RootConfig root = mapper.readValue(configFile, RootConfig.class);

            ApplicationSettings settings = new ApplicationSettings();
            if (root != null && root.zafta != null && root.zafta.counter != null) {
                settings.setCounterId(root.zafta.counter.id);
            }
            if (root != null && root.qms != null && root.qms.server != null) {
                settings.setServerUrl(root.qms.server.url);
            }
            return settings;
        } catch (Exception e) {
            LOGGER.warn("Could not read YAML fallback config: {}", e.getMessage());
            return null;
        }
    }

    private File resolveConfigFile() {
        String[] locations = {
                "config/application.yml",
                "./config/application.yml",
                "app/config/application.yml",
                "./app/config/application.yml"
        };

        for (String loc : locations) {
            File file = new File(loc);
            if (file.exists()) {
                return file;
            }
        }
        return new File("config/application.yml");
    }
}
