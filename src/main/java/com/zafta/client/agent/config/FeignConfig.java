package com.zafta.client.agent.config;

import com.zafta.client.agent.services.AgentTokenService;
import feign.RequestInterceptor;
import feign.Retryer;
import feign.codec.ErrorDecoder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;

import java.net.URI;

@Configuration
public class FeignConfig {

    @Bean
    public RequestInterceptor requestInterceptor(AgentTokenService agentTokenService) {
        return requestTemplate -> {
            applyDynamicServerTarget(requestTemplate, agentTokenService.getServerBaseUrl());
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

    static void applyDynamicServerTarget(feign.RequestTemplate requestTemplate, String serverBaseUrl) {
        if (requestTemplate == null || serverBaseUrl == null || serverBaseUrl.isBlank()) {
            return;
        }
        String basePath = "";
        if (requestTemplate.feignTarget() != null && requestTemplate.feignTarget().url() != null) {
            try {
                String rawPath = URI.create(requestTemplate.feignTarget().url()).getRawPath();
                if (rawPath != null && !rawPath.isBlank() && !"/".equals(rawPath)) {
                    basePath = rawPath.startsWith("/") ? rawPath : "/" + rawPath;
                }
            } catch (Exception ignored) {
                basePath = "";
            }
        }
        String cleanBase = serverBaseUrl.trim();
        while (cleanBase.endsWith("/")) {
            cleanBase = cleanBase.substring(0, cleanBase.length() - 1);
        }
        requestTemplate.target(cleanBase + basePath);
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
