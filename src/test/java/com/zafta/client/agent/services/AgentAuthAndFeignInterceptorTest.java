package com.zafta.client.agent.services;

import com.zafta.client.agent.config.AgentErrorDecoder;
import com.zafta.client.agent.config.FeignConfig;
import com.zafta.client.agent.config.QmsAuthProperties;
import com.zafta.client.agent.ui.AppNotifier;
import feign.Request;
import feign.RequestInterceptor;
import feign.RequestTemplate;
import feign.Response;
import feign.RetryableException;
import feign.Target;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class AgentAuthAndFeignInterceptorTest {

    @Test
    void dynamicFeignTargetRewritesBaseUrlWithoutRestart() {
        QmsAuthProperties urlProps = new QmsAuthProperties();
        urlProps.setClientId("agent_1");
        urlProps.setClientSecret("secret_1");
        AgentTokenService dynamicTokenService = new AgentTokenService(urlProps, "http://localhost:6600");
        RequestInterceptor dynamicInterceptor = new FeignConfig().requestInterceptor(dynamicTokenService);

        RequestTemplate initialTemplate = new RequestTemplate();
        initialTemplate.feignTarget(new Target.HardCodedTarget<>(Object.class, "QMS-SERVICE", "http://localhost:6600/api/v1"));
        initialTemplate.uri("/qms/application/health");
        dynamicInterceptor.apply(initialTemplate);
        assertThat(initialTemplate.url()).isEqualTo("http://localhost:6600/api/v1/qms/application/health");

        dynamicTokenService.reloadConfiguration("http://10.88.77.66:6600", "agent_1", "secret_1");
        RequestTemplate rotatedTemplate = new RequestTemplate();
        rotatedTemplate.feignTarget(new Target.HardCodedTarget<>(Object.class, "QMS-SERVICE", "http://localhost:6600/api/v1"));
        rotatedTemplate.uri("/qms/application/health");
        dynamicInterceptor.apply(rotatedTemplate);
        assertThat(rotatedTemplate.url()).isEqualTo("http://10.88.77.66:6600/api/v1/qms/application/health");
    }

    @Test
    void acquiresCachesRefreshesAndRecoversAgentTokensWithoutExternalNetwork() throws Exception {

        // Spin up minimal real JDK HttpServer or mock HttpClient
        AtomicInteger tokenCalls = new AtomicInteger(0);
        AtomicInteger refreshCalls = new AtomicInteger(0);
        long shortExpiry = Instant.now().plusSeconds(15).toEpochMilli(); // inside 60s skew -> triggers refresh next call
        long longExpiry = Instant.now().plusSeconds(1800).toEpochMilli();
        long refreshExp = Instant.now().plusSeconds(43200).toEpochMilli();

        java.net.http.HttpClient mockHttp = org.mockito.Mockito.mock(java.net.http.HttpClient.class);
        @SuppressWarnings("unchecked")
        java.net.http.HttpResponse<String> okTokenResp = org.mockito.Mockito.mock(java.net.http.HttpResponse.class);
        org.mockito.Mockito.when(okTokenResp.statusCode()).thenReturn(200);
        org.mockito.Mockito.when(okTokenResp.body()).thenReturn("""
                {"succeed":true,"statusCode":1000,"payload":{"accessToken":"tok-initial","refreshToken":"ref-1","accessExpiresAtEpochMs":%d,"refreshExpiresAtEpochMs":%d}}
                """.formatted(shortExpiry, refreshExp));

        @SuppressWarnings("unchecked")
        java.net.http.HttpResponse<String> okRefreshResp = org.mockito.Mockito.mock(java.net.http.HttpResponse.class);
        org.mockito.Mockito.when(okRefreshResp.statusCode()).thenReturn(200);
        org.mockito.Mockito.when(okRefreshResp.body()).thenReturn("""
                {"succeed":true,"statusCode":1000,"payload":{"accessToken":"tok-refreshed","refreshToken":"ref-2","accessExpiresAtEpochMs":%d,"refreshExpiresAtEpochMs":%d}}
                """.formatted(longExpiry, refreshExp));

        org.mockito.Mockito.when(mockHttp.send(
                        org.mockito.ArgumentMatchers.any(),
                        org.mockito.ArgumentMatchers.<java.net.http.HttpResponse.BodyHandler<String>>any()))
                .thenAnswer(inv -> {
                    java.net.http.HttpRequest req = inv.getArgument(0);
                    if (req.uri().getPath().endsWith("/agent/token")) {
                        tokenCalls.incrementAndGet();
                        return okTokenResp;
                    }
                    refreshCalls.incrementAndGet();
                    return okRefreshResp;
                });

        QmsAuthProperties props = new QmsAuthProperties();
        props.setClientId("agent_counter_1");
        props.setClientSecret("secret-123");
        props.setRefreshSkewSeconds(60);

        AgentTokenService service = new AgentTokenService(
                props, "http://localhost:6600", mockHttp, JsonMapper.builder().build());

        assertThat(service.getValidAccessToken()).isEqualTo("tok-initial");
        assertThat(tokenCalls.get()).isEqualTo(1);

        // Next call sees expiry within skew -> proactively refreshes via /agent/refresh
        assertThat(service.getValidAccessToken()).isEqualTo("tok-refreshed");
        assertThat(refreshCalls.get()).isEqualTo(1);

        // Third call hits valid long-lived cached token without network I/O
        assertThat(service.getValidAccessToken()).isEqualTo("tok-refreshed");
        assertThat(refreshCalls.get()).isEqualTo(1);

        // Feign RequestInterceptor injects X-Client-Type & Bearer token
        RequestInterceptor interceptor = new FeignConfig().requestInterceptor(service);
        RequestTemplate template = new RequestTemplate();
        template.uri("/qms/heartbeat/1");
        interceptor.apply(template);
        assertThat(template.headers().get("X-Client-Type")).containsExactly("COUNTER_APP");
        assertThat(template.headers().get("Authorization")).containsExactly("Bearer tok-refreshed");

        // ErrorDecoder invalidates tokens & throws RetryableException on 401
        AgentErrorDecoder errorDecoder = new AgentErrorDecoder(service);
        Request dummyReq = Request.create(
                Request.HttpMethod.GET, "/api/v1/qms/heartbeat/1", Map.of(), null, StandardCharsets.UTF_8, null);
        Response unauthorized = Response.builder()
                .status(401).reason("Unauthorized").request(dummyReq).headers(Collections.emptyMap()).build();
        Exception decoded401 = errorDecoder.decode("QMSClient#updateHeartbeat", unauthorized);
        assertThat(decoded401).isInstanceOf(RetryableException.class);
        // Cached token was cleared; next getValidAccessToken re-authenticates
        assertThat(service.getValidAccessToken()).isEqualTo("tok-initial");
        assertThat(tokenCalls.get()).isEqualTo(2);

        // ErrorDecoder raises tray notification on 403 Forbidden
        AtomicReference<AppNotifier.Notification> trayMsg = new AtomicReference<>();
        AppNotifier.register(trayMsg::set);
        Response forbidden = Response.builder()
                .status(403).reason("Forbidden").request(dummyReq).headers(Collections.emptyMap()).build();
        Exception decoded403 = errorDecoder.decode("QMSClient#invokeNextFromQueue", forbidden);
        assertThat(decoded403).isNotInstanceOf(RetryableException.class);
    }

    @Test
    void authFailureNotifiesOncePerTransitionRespectsCooldownAndRecoversCleanly() throws Exception {
        List<AppNotifier.Notification> notifications = new ArrayList<>();
        List<AppNotifier.AuthStatus> statuses = new ArrayList<>();
        AppNotifier.register(notifications::add);
        AppNotifier.registerAuthStatusListener(statuses::add);

        try {
            // 1. Missing credentials notifies ONCE despite repeated heartbeat/token calls during cooldown
            QmsAuthProperties missingProps = new QmsAuthProperties();
            missingProps.setClientId("");
            missingProps.setClientSecret("");
            missingProps.setFailureCooldownSeconds(60);

            java.net.http.HttpClient mockHttp = org.mockito.Mockito.mock(java.net.http.HttpClient.class);
            AgentTokenService missingService = new AgentTokenService(
                    missingProps, "http://localhost:6600", mockHttp, JsonMapper.builder().build());

            assertThat(missingService.getValidAccessToken()).isNull();
            assertThat(missingService.getValidAccessToken()).isNull();
            assertThat(missingService.getValidAccessToken()).isNull();
            assertThat(missingService.getAuthStatus()).isEqualTo(AppNotifier.AuthStatus.MISSING_CREDENTIALS);
            assertThat(missingService.isInAuthFailureCooldown()).isTrue();
            javax.swing.SwingUtilities.invokeAndWait(() -> {});
            assertThat(notifications).hasSize(1);
            assertThat(statuses).contains(AppNotifier.AuthStatus.MISSING_CREDENTIALS);

            // 2. Rejected credentials (HTTP 401): notifies ONCE, respects 60s cooldown, and 401 decoder does not retry
            notifications.clear();
            QmsAuthProperties badProps = new QmsAuthProperties();
            badProps.setClientId("agent_1");
            badProps.setClientSecret("wrong");
            badProps.setFailureCooldownSeconds(60);

            AtomicInteger tokenHttpCalls = new AtomicInteger(0);
            @SuppressWarnings("unchecked")
            java.net.http.HttpResponse<String> unauthorizedResp = org.mockito.Mockito.mock(java.net.http.HttpResponse.class);
            org.mockito.Mockito.when(unauthorizedResp.statusCode()).thenReturn(401);
            org.mockito.Mockito.when(unauthorizedResp.body()).thenReturn("{\"succeed\":false}");
            @SuppressWarnings("unchecked")
            java.net.http.HttpResponse<String> okResp = org.mockito.Mockito.mock(java.net.http.HttpResponse.class);
            long longExpiry = Instant.now().plusSeconds(1800).toEpochMilli();
            long refreshExp = Instant.now().plusSeconds(43200).toEpochMilli();
            org.mockito.Mockito.when(okResp.statusCode()).thenReturn(200);
            org.mockito.Mockito.when(okResp.body()).thenReturn("""
                    {"succeed":true,"statusCode":1000,"payload":{"accessToken":"tok-ok","refreshToken":"ref-ok","accessExpiresAtEpochMs":%d,"refreshExpiresAtEpochMs":%d}}
                    """.formatted(longExpiry, refreshExp));

            AtomicReference<java.net.http.HttpResponse<String>> currentResp = new AtomicReference<>(unauthorizedResp);
            org.mockito.Mockito.when(mockHttp.send(
                            org.mockito.ArgumentMatchers.any(),
                            org.mockito.ArgumentMatchers.<java.net.http.HttpResponse.BodyHandler<String>>any()))
                    .thenAnswer(inv -> {
                        tokenHttpCalls.incrementAndGet();
                        return currentResp.get();
                    });

            AgentTokenService authService = new AgentTokenService(
                    badProps, "http://localhost:6600", mockHttp, JsonMapper.builder().build());

            assertThat(authService.getValidAccessToken()).isNull();
            assertThat(authService.getValidAccessToken()).isNull();
            assertThat(authService.getValidAccessToken()).isNull();
            assertThat(tokenHttpCalls.get()).isEqualTo(1);
            assertThat(authService.getAuthStatus()).isEqualTo(AppNotifier.AuthStatus.AUTH_REJECTED);
            javax.swing.SwingUtilities.invokeAndWait(() -> {});
            assertThat(notifications).hasSize(1);

            AgentErrorDecoder decoder = new AgentErrorDecoder(authService);
            Request req = Request.create(
                    Request.HttpMethod.GET, "/api/v1/qms/heartbeat/1", Map.of(), null, StandardCharsets.UTF_8, null);
            Response res401 = Response.builder()
                    .status(401).reason("Unauthorized").request(req).headers(Collections.emptyMap()).build();
            assertThat(decoder.decode("QMSClient#updateHeartbeat", res401))
                    .isNotInstanceOf(RetryableException.class);

            // 3. Recovery resets cooldown and flips status to AUTHENTICATED
            badProps.setFailureCooldownSeconds(0);
            AgentTokenService recoverService = new AgentTokenService(
                    badProps, "http://localhost:6600", mockHttp, JsonMapper.builder().build());
            assertThat(recoverService.getValidAccessToken()).isNull();
            assertThat(recoverService.getAuthStatus()).isEqualTo(AppNotifier.AuthStatus.AUTH_REJECTED);
            currentResp.set(okResp);
            assertThat(recoverService.getValidAccessToken()).isEqualTo("tok-ok");
            assertThat(recoverService.getAuthStatus()).isEqualTo(AppNotifier.AuthStatus.AUTHENTICATED);
            assertThat(recoverService.isInAuthFailureCooldown()).isFalse();
        } finally {
            AppNotifier.register(null);
            AppNotifier.registerAuthStatusListener(null);
        }
    }
}
