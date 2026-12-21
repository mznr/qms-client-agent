package com.zafta.client.agent.config;

import com.zafta.client.agent.services.AgentTokenService;
import feign.Request;
import feign.RequestInterceptor;
import feign.RetryableException;
import feign.Retryer;
import feign.codec.ErrorDecoder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;

import java.net.URI;
import java.util.concurrent.TimeUnit;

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
    public Request.Options feignRequestOptions() {
        return new Request.Options(3000L, TimeUnit.MILLISECONDS, 6000L, TimeUnit.MILLISECONDS, true);
    }

    @Bean
    public Retryer feignRetryer() {
        // Max 2 attempts total: allow retry only on explicit 401 token-refresh or idempotent GET requests
        return new Retryer() {
            private final Retryer delegate = new Retryer.Default(100L, 200L, 2);

            @Override
            public void continueOrPropagate(RetryableException e) {
                boolean isAuthRefresh = e.status() == 401;
                boolean isIdempotentGet = e.method() == Request.HttpMethod.GET;
                if (!isAuthRefresh && !isIdempotentGet) {
                    throw e;
                }
                delegate.continueOrPropagate(e);
            }

            @Override
            public Retryer clone() {
                return feignRetryer();
            }
        };
    }
}
