package com.zafta.client.agent.config;

import lombok.Getter;
import lombok.Setter;
import lombok.ToString;

@Getter
@Setter
@ToString
public class ApplicationSettings {
    private String port;
    private String counterId;
    private String serverUrl;
    private String clientId;
    private String clientSecret;
    private boolean credentialsUpdated;
    private boolean counterIdChanged;
    private boolean serverUrlChanged;
}
