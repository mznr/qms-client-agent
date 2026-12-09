package com.zafta.client.agent.services;

import com.zafta.client.agent.config.FeignConfig;
import com.zafta.client.agent.config.QmsAuthProperties;
import com.zafta.client.agent.feign.QMSClient;
import com.zafta.client.agent.models.ResponseMessage;
import com.zafta.client.agent.ui.AppNotifier;
import feign.FeignException;
import feign.Request;
import feign.RequestInterceptor;
import feign.RequestTemplate;
import feign.Response;
import feign.RetryableException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import javax.swing.SwingUtilities;
import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

class QMSAgentConnectionStatusTest {

    @AfterEach
    void resetNotifier() {
        AppNotifier.register(null);
        AppNotifier.registerAuthStatusListener(null);
        AppNotifier.registerConnectionStatusListener(null);
        AppNotifier.updateAuthStatus(AppNotifier.AuthStatus.UNINITIALIZED);
        AppNotifier.updateConnectionStatus(AppNotifier.ConnectionStatus.UNINITIALIZED);
    }

    @Test
    void disconnectMarksTokenUnverifiedAndReconnectRestoresAuthenticatedWithTransitionOnlyAlerts() throws Exception {
        List<AppNotifier.Notification> notifications = new ArrayList<>();
        List<AppNotifier.AuthStatus> authEvents = new ArrayList<>();
        List<AppNotifier.ConnectionStatus> connEvents = new ArrayList<>();
        AppNotifier.register(notifications::add);
        AppNotifier.registerAuthStatusListener(authEvents::add);
        AppNotifier.registerConnectionStatusListener(connEvents::add);

        AgentTokenService tokenService = mockAuthenticatedTokenService();
        assertThat(tokenService.getValidAccessToken()).isEqualTo("tok-live");
        assertThat(tokenService.getAuthStatus()).isEqualTo(AppNotifier.AuthStatus.AUTHENTICATED);

        QMSClient qmsClient = mock(QMSClient.class);
        CounterHIDDisplayService hidService = mock(CounterHIDDisplayService.class);
        QMSAgentService agentService = new QMSAgentService(hidService, qmsClient, new ObjectMapper(), tokenService);
        ReflectionTestUtils.setField(agentService, "counterId", 1);
        MutableClock clock = new MutableClock(Instant.parse("2026-12-09T09:00:00Z"));
        agentService.setClockForTesting(clock);

        ResponseMessage ok = new ResponseMessage();
        ok.setSucceed(true);
        ok.setStatusCode(1000);
        when(qmsClient.updateHeartbeat(1)).thenReturn(ok);

        // 1. Initial healthy heartbeat -> CONNECTED + AUTHENTICATED (no connection balloon on initial connect)
        agentService.sendHeartbeat();
        SwingUtilities.invokeAndWait(() -> {});
        assertThat(AppNotifier.getCurrentConnectionStatus()).isEqualTo(AppNotifier.ConnectionStatus.CONNECTED);
        assertThat(tokenService.getAuthStatus()).isEqualTo(AppNotifier.AuthStatus.AUTHENTICATED);
        assertThat(notifications).isEmpty();

        // 2. Server closes -> first failure at +5s stays CONNECTED within 10s grace; second at +10s triggers DISCONNECTED + UNVERIFIED
        Request req = Request.create(Request.HttpMethod.GET, "http://localhost:6600/api/v1/qms/heartbeat/1",
                Map.of(), null, StandardCharsets.UTF_8, null);
        when(qmsClient.updateHeartbeat(1)).thenThrow(
                new RetryableException(-1, "Connection refused", Request.HttpMethod.GET, 0L, req));

        clock.advanceSeconds(5);
        agentService.sendHeartbeat();
        SwingUtilities.invokeAndWait(() -> {});
        assertThat(AppNotifier.getCurrentConnectionStatus()).isEqualTo(AppNotifier.ConnectionStatus.CONNECTED);
        assertThat(tokenService.getAuthStatus()).isEqualTo(AppNotifier.AuthStatus.AUTHENTICATED);
        assertThat(notifications).isEmpty();

        clock.advanceSeconds(5); // total 10s elapsed & 2nd consecutive failure
        agentService.sendHeartbeat();
        clock.advanceSeconds(5);
        agentService.sendHeartbeat(); // repeated 5s tick while still down must NOT duplicate balloon
        SwingUtilities.invokeAndWait(() -> {});

        assertThat(AppNotifier.getCurrentConnectionStatus()).isEqualTo(AppNotifier.ConnectionStatus.DISCONNECTED);
        assertThat(tokenService.getAuthStatus()).isEqualTo(AppNotifier.AuthStatus.UNVERIFIED);
        assertThat(tokenService.getValidAccessToken()).isEqualTo("tok-live");
        assertThat(notifications).hasSize(1);
        assertThat(notifications.get(0).title()).isEqualTo("قطع ارتباط با سرور");

        // 3. Server comes back -> heartbeat succeeds -> CONNECTED + AUTHENTICATED + single reconnect info
        clock.advanceSeconds(5);
        doReturn(ok).when(qmsClient).updateHeartbeat(1);
        agentService.sendHeartbeat();
        clock.advanceSeconds(5);
        agentService.sendHeartbeat();
        SwingUtilities.invokeAndWait(() -> {});

        assertThat(AppNotifier.getCurrentConnectionStatus()).isEqualTo(AppNotifier.ConnectionStatus.CONNECTED);
        assertThat(tokenService.getAuthStatus()).isEqualTo(AppNotifier.AuthStatus.AUTHENTICATED);
        assertThat(notifications).hasSize(2);
        assertThat(notifications.get(1).title()).isEqualTo("برقراری ارتباط با سرور");
        assertThat(authEvents).contains(
                AppNotifier.AuthStatus.AUTHENTICATED,
                AppNotifier.AuthStatus.UNVERIFIED,
                AppNotifier.AuthStatus.AUTHENTICATED
        );
        assertThat(connEvents).contains(
                AppNotifier.ConnectionStatus.CONNECTED,
                AppNotifier.ConnectionStatus.DISCONNECTED,
                AppNotifier.ConnectionStatus.CONNECTED
        );
    }

    @Test
    void http500AndRapidTransientFailuresDoNotTriggerFalseDisconnectAndProcess1003Recall() throws Exception {
        List<AppNotifier.Notification> notifications = new ArrayList<>();
        AppNotifier.register(notifications::add);

        AgentTokenService tokenService = mockAuthenticatedTokenService();
        assertThat(tokenService.getValidAccessToken()).isEqualTo("tok-live");

        QMSClient qmsClient = mock(QMSClient.class);
        CounterHIDDisplayService hidService = mock(CounterHIDDisplayService.class);
        QMSAgentService agentService = new QMSAgentService(hidService, qmsClient, new ObjectMapper(), tokenService);
        ReflectionTestUtils.setField(agentService, "counterId", 1);
        MutableClock clock = new MutableClock(Instant.parse("2026-12-09T09:10:00Z"));
        agentService.setClockForTesting(clock);

        ResponseMessage ok = new ResponseMessage();
        ok.setSucceed(true);
        ok.setStatusCode(1000);
        when(qmsClient.updateHeartbeat(1)).thenReturn(ok);

        agentService.sendHeartbeat();
        SwingUtilities.invokeAndWait(() -> {});
        assertThat(AppNotifier.getCurrentConnectionStatus()).isEqualTo(AppNotifier.ConnectionStatus.CONNECTED);

        // Two rapid transport blips within 4s (< 10s grace window) must NOT mark DISCONNECTED
        Request recallReq = Request.create(Request.HttpMethod.GET, "http://localhost:6600/api/v1/turns/recall/1",
                Map.of(), null, StandardCharsets.UTF_8, null);
        RetryableException blip = new RetryableException(-1, "Read timed out", Request.HttpMethod.GET, 0L, recallReq);
        clock.advanceSeconds(2);
        agentService.handleShortcutException(blip);
        clock.advanceSeconds(2);
        agentService.handleShortcutException(blip);
        SwingUtilities.invokeAndWait(() -> {});

        assertThat(AppNotifier.getCurrentConnectionStatus()).isEqualTo(AppNotifier.ConnectionStatus.CONNECTED);
        assertThat(tokenService.getAuthStatus()).isEqualTo(AppNotifier.AuthStatus.AUTHENTICATED);

        // HTTP 500 from QMS endpoint proves server is reachable -> keeps CONNECTED + AUTHENTICATED and resets failure streak
        Response resp500 = Response.builder()
                .status(500).reason("Internal Server Error").request(recallReq).headers(Collections.emptyMap()).build();
        FeignException feign500 = FeignException.errorStatus("QMSClient#recallFromQueue", resp500);
        assertThat(QMSAgentService.isConnectivityFailure(feign500)).isFalse();

        notifications.clear();
        clock.advanceSeconds(12); // past 10s since first heartbeat, but 500 proves reachability
        agentService.handleShortcutException(feign500);
        SwingUtilities.invokeAndWait(() -> {});

        assertThat(AppNotifier.getCurrentConnectionStatus()).isEqualTo(AppNotifier.ConnectionStatus.CONNECTED);
        assertThat(tokenService.getAuthStatus()).isEqualTo(AppNotifier.AuthStatus.AUTHENTICATED);
        assertThat(notifications).hasSize(1);
        assertThat(notifications.get(0).message()).contains("خطای داخلی سرور سامانه");

        // HTTP 503 gateway error counts as connectivity failure
        Response resp503 = Response.builder()
                .status(503).reason("Service Unavailable").request(recallReq).headers(Collections.emptyMap()).build();
        assertThat(QMSAgentService.isConnectivityFailure(
                FeignException.errorStatus("QMSClient#recallFromQueue", resp503))).isTrue();

        // Business code 1003 (no turn invoked yet) maps cleanly in processResponse
        notifications.clear();
        ResponseMessage noInvokedResp = new ResponseMessage();
        noInvokedResp.setSucceed(false);
        noInvokedResp.setStatusCode(1003);
        noInvokedResp.setContent("No one has been invoked yet.");
        agentService.processResponse(noInvokedResp);
        SwingUtilities.invokeAndWait(() -> {});
        assertThat(notifications).hasSize(1);
        assertThat(notifications.get(0).message()).contains("فردی برای فراخوانی مجدد وجود ندارد.");
    }

    @Test
    @SuppressWarnings("unchecked")
    void unauthenticatedHealthProbeTracksConnectionAndSkipsAuthHeader() throws Exception {
        // Missing credentials: health probe tracks CONNECTED / DISCONNECTED without calling updateHeartbeat
        QmsAuthProperties missingProps = new QmsAuthProperties();
        missingProps.setClientId("");
        missingProps.setClientSecret("");
        HttpClient mockHttp = mock(HttpClient.class);
        AgentTokenService missingTokenService = new AgentTokenService(
                missingProps, "http://localhost:6600", mockHttp, JsonMapper.builder().build());

        QMSClient qmsClient = mock(QMSClient.class);
        CounterHIDDisplayService hidService = mock(CounterHIDDisplayService.class);
        QMSAgentService agentService = new QMSAgentService(hidService, qmsClient, new ObjectMapper(), missingTokenService);
        ReflectionTestUtils.setField(agentService, "counterId", 1);
        MutableClock clock = new MutableClock(Instant.parse("2026-12-09T09:20:00Z"));
        agentService.setClockForTesting(clock);

        ResponseMessage healthy = new ResponseMessage();
        healthy.setSucceed(true);
        healthy.setStatusCode(1000);
        when(qmsClient.checkHealth()).thenReturn(healthy);

        agentService.sendHeartbeat();
        assertThat(AppNotifier.getCurrentConnectionStatus()).isEqualTo(AppNotifier.ConnectionStatus.CONNECTED);
        assertThat(missingTokenService.getAuthStatus()).isEqualTo(AppNotifier.AuthStatus.MISSING_CREDENTIALS);
        verify(qmsClient, never()).updateHeartbeat(anyInt());

        // Disconnecting after grace window (2 failures & 10s) preserves MISSING_CREDENTIALS rather than masking it as UNVERIFIED
        Request healthReq = Request.create(Request.HttpMethod.GET, "http://localhost:6600/api/v1/qms/application/health",
                Map.of(), null, StandardCharsets.UTF_8, null);
        when(qmsClient.checkHealth()).thenThrow(
                new RetryableException(-1, "Connection refused", Request.HttpMethod.GET, 0L, healthReq));
        clock.advanceSeconds(5);
        agentService.sendHeartbeat();
        assertThat(AppNotifier.getCurrentConnectionStatus()).isEqualTo(AppNotifier.ConnectionStatus.CONNECTED);

        clock.advanceSeconds(5);
        agentService.sendHeartbeat();
        assertThat(AppNotifier.getCurrentConnectionStatus()).isEqualTo(AppNotifier.ConnectionStatus.DISCONNECTED);
        assertThat(missingTokenService.getAuthStatus()).isEqualTo(AppNotifier.AuthStatus.MISSING_CREDENTIALS);

        // Feign interceptor skips Authorization header on /qms/application/health
        AgentTokenService spyTokenService = mock(AgentTokenService.class);
        RequestInterceptor interceptor = new FeignConfig().requestInterceptor(spyTokenService);
        RequestTemplate template = new RequestTemplate();
        template.uri("/qms/application/health");
        interceptor.apply(template);
        verify(spyTokenService, never()).getValidAccessToken();
        assertThat(template.headers()).doesNotContainKey("Authorization");

        // NETWORK_ERROR cooldown clears immediately when /qms/application/health succeeds
        QmsAuthProperties netProps = new QmsAuthProperties();
        netProps.setClientId("agent_1");
        netProps.setClientSecret("secret-1");
        netProps.setFailureCooldownSeconds(60);

        HttpResponse<String> okResp = mock(HttpResponse.class);
        long exp = Instant.now().plusSeconds(1800).toEpochMilli();
        long refExp = Instant.now().plusSeconds(43200).toEpochMilli();
        when(okResp.statusCode()).thenReturn(200);
        when(okResp.body()).thenReturn("""
                {"succeed":true,"statusCode":1000,"payload":{"accessToken":"tok-recovered","refreshToken":"ref-1","accessExpiresAtEpochMs":%d,"refreshExpiresAtEpochMs":%d}}
                """.formatted(exp, refExp));

        when(mockHttp.send(any(), any(HttpResponse.BodyHandler.class)))
                .thenThrow(new IOException("Connection refused"))
                .thenReturn(okResp);

        AgentTokenService netService = new AgentTokenService(
                netProps, "http://localhost:6600", mockHttp, JsonMapper.builder().build());
        QMSAgentService recoveringAgent = new QMSAgentService(hidService, qmsClient, new ObjectMapper(), netService);
        ReflectionTestUtils.setField(recoveringAgent, "counterId", 1);

        // First tick fails auth with NETWORK_ERROR (enters 60s cooldown)
        recoveringAgent.sendHeartbeat();
        assertThat(netService.getAuthStatus()).isEqualTo(AppNotifier.AuthStatus.NETWORK_ERROR);
        assertThat(netService.isInAuthFailureCooldown()).isTrue();

        // Server recovers -> health probe succeeds -> clears cooldown and authenticates immediately
        reset(qmsClient);
        when(qmsClient.checkHealth()).thenReturn(healthy);
        when(qmsClient.updateHeartbeat(1)).thenReturn(healthy);
        recoveringAgent.sendHeartbeat();

        assertThat(netService.getAuthStatus()).isEqualTo(AppNotifier.AuthStatus.AUTHENTICATED);
        assertThat(AppNotifier.getCurrentConnectionStatus()).isEqualTo(AppNotifier.ConnectionStatus.CONNECTED);
        verify(qmsClient).updateHeartbeat(1);
    }

    @SuppressWarnings("unchecked")
    private static AgentTokenService mockAuthenticatedTokenService() throws Exception {
        QmsAuthProperties props = new QmsAuthProperties();
        props.setClientId("agent_1");
        props.setClientSecret("secret-1");
        props.setRefreshSkewSeconds(60);

        HttpClient mockHttp = mock(HttpClient.class);
        HttpResponse<String> okResp = mock(HttpResponse.class);
        long exp = Instant.now().plusSeconds(1800).toEpochMilli();
        long refExp = Instant.now().plusSeconds(43200).toEpochMilli();
        when(okResp.statusCode()).thenReturn(200);
        when(okResp.body()).thenReturn("""
                {"succeed":true,"statusCode":1000,"payload":{"accessToken":"tok-live","refreshToken":"ref-1","accessExpiresAtEpochMs":%d,"refreshExpiresAtEpochMs":%d}}
                """.formatted(exp, refExp));
        when(mockHttp.send(any(), any(HttpResponse.BodyHandler.class))).thenReturn(okResp);

        return new AgentTokenService(props, "http://localhost:6600", mockHttp, JsonMapper.builder().build());
    }

    @Test
    void reloadRuntimeConfigurationUpdatesCounterIdForSubsequentHeartbeatsWithoutRestart() throws Exception {
        AgentTokenService tokenService = mockAuthenticatedTokenService();
        QMSClient qmsClient = mock(QMSClient.class);
        CounterHIDDisplayService hidService = mock(CounterHIDDisplayService.class);
        QMSAgentService agentService = new QMSAgentService(hidService, qmsClient, new ObjectMapper(), tokenService);
        ReflectionTestUtils.setField(agentService, "counterId", 1);

        ResponseMessage ok = new ResponseMessage();
        ok.setSucceed(true);
        ok.setStatusCode(1000);
        when(qmsClient.updateHeartbeat(1)).thenReturn(ok);
        when(qmsClient.updateHeartbeat(9)).thenReturn(ok);

        agentService.sendHeartbeat();
        verify(qmsClient).updateHeartbeat(1);

        agentService.reloadRuntimeConfiguration(9, true);
        agentService.sendHeartbeat();
        verify(qmsClient).updateHeartbeat(9);
    }

    private static final class MutableClock extends Clock {
        private final AtomicReference<Instant> current;

        private MutableClock(Instant initial) {
            this.current = new AtomicReference<>(initial);
        }

        void advanceSeconds(long seconds) {
            current.updateAndGet(now -> now.plusSeconds(seconds));
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current.get();
        }
    }
}
