package com.zafta.client.agent.services;

import com.zafta.client.agent.feign.QMSClient;
import com.zafta.client.agent.models.ResponseMessage;
import com.zafta.client.agent.models.online.CounterOfflineTurnRequest;
import com.zafta.client.agent.models.online.CounterOfflineTurnResult;
import com.zafta.client.agent.models.online.OnlineServiceOption;
import com.zafta.client.agent.models.online.OnlineTurnLookupItem;
import com.zafta.client.agent.ui.AppNotifier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class OfflineTurnAgentFlowUnitTest {

    @AfterEach
    void resetNotifier() {
        AppNotifier.register(null);
        AppNotifier.registerAuthStatusListener(null);
        AppNotifier.registerConnectionStatusListener(null);
        AppNotifier.updateAuthStatus(AppNotifier.AuthStatus.UNINITIALIZED);
        AppNotifier.updateConnectionStatus(AppNotifier.ConnectionStatus.UNINITIALIZED);
    }

    @Test
    void normalizeCounterInputConvertsPersianAndArabicDigitsAndTrims() {
        assertThat(QMSAgentService.normalizeCounterInput(" \u06F0\u06F0\u06F1\u06F0\u06F0\u06F1\u06F7\u06F7\u06F1\u06F2 "))
                .isEqualTo("0010017712");
        assertThat(QMSAgentService.normalizeCounterInput("TK-\u06F7F9A2C-\u0668H\u06F3"))
                .isEqualTo("TK-7F9A2C-8H3");
        assertThat(QMSAgentService.normalizeCounterInput(null)).isEmpty();
        assertThat(QMSAgentService.isValidIranianNationalId("0010017712")).isTrue();
        assertThat(QMSAgentService.isValidIranianNationalId("\u06F0\u06F0\u06F1\u06F0\u06F0\u06F1\u06F7\u06F7\u06F1\u06F2")).isTrue();
        assertThat(QMSAgentService.isValidIranianNationalId("0000000000")).isFalse();
        assertThat(QMSAgentService.isValidIranianNationalId("1111111111")).isFalse();
        assertThat(QMSAgentService.isValidIranianNationalId("12345abcde")).isFalse();
    }

    @Test
    void lookupSubmitOfflineActionAndCompleteCurrentTurnWorkEndToEnd() {
        AgentTokenService tokenService = mock(AgentTokenService.class);
        when(tokenService.getValidAccessToken()).thenReturn("agent-tok");

        QMSClient qmsClient = mock(QMSClient.class);
        CounterHIDDisplayService hidService = mock(CounterHIDDisplayService.class);
        QMSAgentService agentService = new QMSAgentService(hidService, qmsClient, new ObjectMapper(), tokenService);
        ReflectionTestUtils.setField(agentService, "counterId", 4);

        OnlineTurnLookupItem lookupItem = OnlineTurnLookupItem.builder()
                .turnId("turn-1")
                .turnRefCode("TK-7F9A2C-8H3")
                .date(LocalDate.of(2026, 12, 30))
                .time(LocalTime.of(10, 30))
                .nationalId("0010017712")
                .serviceId("svc-1")
                .serviceTitle("افتتاح حساب")
                .invocationNumber(105)
                .status("PRESENCE")
                .build();

        ResponseMessage lookupResp = new ResponseMessage(true, 1000, "OK", List.of(lookupItem));
        when(qmsClient.lookupOnlineTurns("TK-7F9A2C-8H3")).thenReturn(lookupResp);

        List<OnlineTurnLookupItem> found = agentService.lookupOnlineTurns(" TK-\u06F7F9A2C-\u0668H\u06F3 ");
        assertThat(found).hasSize(1);
        assertThat(found.get(0).getTurnRefCode()).isEqualTo("TK-7F9A2C-8H3");
        assertThat(found.get(0).getInvocationNumber()).isEqualTo(105);

        OnlineServiceOption svcOpt = OnlineServiceOption.builder().id("svc-1").serviceId("svc-1").title("افتتاح حساب").assignedToCounter(true).build();
        when(qmsClient.listOnlineServices(4)).thenReturn(new ResponseMessage(true, 1000, "OK", List.of(svcOpt)));
        assertThat(agentService.listOnlineServices()).hasSize(1);

        OnlineServiceOption aliased = new ObjectMapper().readValue("{\"serviceId\":\"svc-alias\",\"title\":\"خدمت تست\",\"assignedToCounter\":false}", OnlineServiceOption.class);
        assertThat(aliased.getId()).isEqualTo("svc-alias");
        assertThat(aliased.isAssignedToCounter()).isFalse();

        CounterOfflineTurnResult offlineResult = CounterOfflineTurnResult.builder()
                .turnId("turn-1")
                .turnRefCode("TK-7F9A2C-8H3")
                .nationalId("0010017712")
                .counterId(4)
                .status("PROCESSING")
                .verificationMode("OFFLINE_HMAC")
                .queuedForCentralSync(true)
                .message("پذیرش و فراخوان ثبت شد")
                .build();
        when(qmsClient.submitCounterOfflineTurnAction(any())).thenReturn(new ResponseMessage(true, 1000, "OK", offlineResult));

        CounterOfflineTurnRequest req = CounterOfflineTurnRequest.builder()
                .turnRefCode("TK-\u06F7F9A2C-\u0668H\u06F3")
                .nationalId("\u06F0\u06F0\u06F1\u06F0\u06F0\u06F1\u06F7\u06F7\u06F1\u06F2")
                .serviceId("svc-1")
                .mode(CounterOfflineTurnRequest.ActionMode.START_SERVING)
                .build();
        CounterOfflineTurnResult res = agentService.submitOfflineTurnAction(req);
        assertThat(res.getCounterId()).isEqualTo(4);
        assertThat(res.getVerificationMode()).isEqualTo("OFFLINE_HMAC");
        verify(qmsClient).submitCounterOfflineTurnAction(argThat(r ->
                r.getCounterId() == 4
                        && "TK-7F9A2C-8H3".equals(r.getTurnRefCode())
                        && "0010017712".equals(r.getNationalId())));

        when(qmsClient.completeCurrentTurn(4)).thenReturn(new ResponseMessage(true, 1000, "OK", true));
        assertThat(agentService.completeCurrentTurn()).isTrue();
        verify(qmsClient).completeCurrentTurn(4);
    }
}
