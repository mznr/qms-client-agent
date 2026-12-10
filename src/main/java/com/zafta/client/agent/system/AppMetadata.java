package com.zafta.client.agent.system;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/**
 * Provides application metadata and retrieves the build version generated
 * from {@code pom.xml} via {@code META-INF/build-info.properties}.
 */
public final class AppMetadata {

    public static final String APP_NAME = "QMS Client Agent";
    public static final String APP_DESCRIPTION = "Zafta QMS Client";

    private AppMetadata() {
    }

    public static String getAppVersion() {
        try (InputStream input = AppMetadata.class.getResourceAsStream("/META-INF/build-info.properties")) {
            if (input != null) {
                Properties props = new Properties();
                props.load(input);
                String buildVersion = props.getProperty("build.version");
                if (buildVersion != null && !buildVersion.isBlank()) {
                    return buildVersion.trim();
                }
            }
        } catch (IOException ignored) {
            // Fall back to package/dev version below
        }
        Package pkg = AppMetadata.class.getPackage();
        String implVersion = pkg != null ? pkg.getImplementationVersion() : null;
        return (implVersion != null && !implVersion.isBlank()) ? implVersion.trim() : "dev";
    }
}
