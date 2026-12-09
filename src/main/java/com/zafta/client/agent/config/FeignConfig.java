package com.zafta.client.agent.config;

import com.zafta.client.agent.services.AgentTokenService;
import feign.RequestInterceptor;
import feign.Retryer;
import feign.codec.ErrorDecoder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;

@Configuration
public class FeignConfig {

    @Bean
    public RequestInterceptor requestInterceptor(AgentTokenService agentTokenService) {
        return requestTemplate -> {
            requestTemplate.header("X-Client-Type", "COUNTER_APP");
            String url = requestTemplate.url();
            if (url != null && (url.contains("/auth/agent/") || url.contains("/qms/application/health"))) {
                return;
            }
            String accessToken = agentTokenService.getValidAccessToken();
            if (accessToken != null && !accessToken.isBlank()) {
                requestTemplate.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken);
            }
        };
    }

    @Bean
    public ErrorDecoder errorDecoder(AgentTokenService agentTokenService) {
        return new AgentErrorDecoder(agentTokenService);
    }

    @Bean
    public Retryer feignRetryer() {
        // Max 2 attempts total (initial attempt + 1 re-authenticated retry on 401)
        return new Retryer.Default(100L, 200L, 2);
    }
}
