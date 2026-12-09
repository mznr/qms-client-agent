package com.zafta.client.agent.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "qms.auth")
public class QmsAuthProperties {
    private String clientId = "";
    private String clientSecret = "";
    private long refreshSkewSeconds = 60;
    private long failureCooldownSeconds = 60;
    private long disconnectGraceSeconds = 10;
    private int disconnectFailureThreshold = 2;
}
