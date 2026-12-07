package com.zafta.client.agent.config.pojos;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public class QmsConfig {
    public QmsServerConfig server;
    public QmsAuthConfig auth;
}
