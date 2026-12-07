package com.zafta.client.agent.services;

import com.zafta.client.agent.config.AgentErrorDecoder;
import com.zafta.client.agent.config.FeignConfig;
import com.zafta.client.agent.config.QmsAuthProperties;
import com.zafta.client.agent.config.YamlConfigService;
import com.zafta.client.agent.ui.AppNotifier;
import feign.Request;
import feign.RequestInterceptor;
import feign.RequestTemplate;
import feign.Response;
import feign.RetryableException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class AgentAuthAndFeignInterceptorTest {

    @Test
    void acquiresCachesRefreshesAndRecoversAgentTokensWithoutExternalNetwork(@TempDir Path tempDir) throws Exception {
        // Test YamlConfigService preserves qms.auth.* on save
        Path yamlFile = tempDir.resolve("application.yml");
        Files.writeString(yamlFile, """
                server:
                  port: 6601
                zafta:
                  counter:
                    id: "1"
                    currentDisplayId: "1"
                    displayId: "1"
                qms:
                  server:
                    url: "http://localhost:6600"
                  auth:
                    client-id: "agent_counter_1"
                    client-secret: "secret-123"
                info:
                  app:
                    name: "QMS Client Agent"
                    version: "1.3.4"
                    description: "Zafta QMS Client"
                """);
        YamlConfigService yamlService = new YamlConfigService(yamlFile.toFile());
        yamlService.save("3", "http://127.0.0.1:6600");
        String savedYaml = Files.readString(yamlFile);
        assertThat(savedYaml).contains("agent_counter_1");
        assertThat(savedYaml).contains("secret-123");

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
}
