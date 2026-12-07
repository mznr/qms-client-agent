package com.zafta.client.agent.config.pojos;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public class QmsAuthConfig {
    @JsonProperty("client-id")
    public String clientId;

    @JsonProperty("client-secret")
    public String clientSecret;
}
