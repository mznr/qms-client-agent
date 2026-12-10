package com.zafta.client.agent.services;

import com.zafta.client.agent.feign.QMSClient;
import com.zafta.client.agent.mappers.GenericMapper;
import com.zafta.client.agent.models.CounterHidDisplayAckRequest;
import com.zafta.client.agent.models.CounterHidDisplayConfigDTO;
import com.zafta.client.agent.models.ResponseMessage;
import com.zafta.client.agent.models.counter.Counter;
import com.zafta.client.agent.models.counter.DisplayType;
import org.hid4java.HidDevice;
import org.hid4java.HidServices;
import org.hid4java.event.HidServicesEvent;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyByte;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CounterHIDDisplayServiceTest {

    @Test
    void doesNotAckIdChangeWhenUsbDisplayIsDisconnectedOrDetached() {
        GenericMapper mapper = mock(GenericMapper.class);
        QMSClient qmsClient = mock(QMSClient.class);
        ObjectMapper objectMapper = new ObjectMapper();
        CounterHIDDisplayService service = new CounterHIDDisplayService(mapper, qmsClient, objectMapper);
        service.updateCounterId(3);

        Counter counter = new Counter();
        counter.setId(3);
        counter.setDisplayId(1);
        counter.setDisplayType(DisplayType.DOT_MATRIX_HID);
        ResponseMessage counterResp = new ResponseMessage();
        counterResp.setSucceed(true);
        counterResp.setPayload(counter);
        when(qmsClient.getCounter(3)).thenReturn(counterResp);
        when(mapper.convertToDto(counter, Counter.class)).thenReturn(counter);

        CounterHidDisplayConfigDTO cfg = CounterHidDisplayConfigDTO.builder()
                .counterId(3)
                .currentDisplayId(1)
                .text("خوش آمدید")
                .onDurationSeconds(30)
                .configVersion(2L)
                .pendingCurrentDisplayId(1)
                .pendingNewDisplayId(6)
                .build();
        ResponseMessage cfgResp = new ResponseMessage();
        cfgResp.setSucceed(true);
        cfgResp.setPayload(cfg);
        when(qmsClient.getCounterHidDisplayConfig(3)).thenReturn(cfgResp);

        // Simulate previously attached device that was subsequently detached
        HidDevice staleDevice = mock(HidDevice.class);
        when(staleDevice.isVidPidSerial(0xc251, (short) 0x2201, null)).thenReturn(true);
        when(staleDevice.isOpen()).thenReturn(true);
        ReflectionTestUtils.setField(service, "handle", staleDevice);

        HidServicesEvent detachEvent = mock(HidServicesEvent.class);
        when(detachEvent.getHidDevice()).thenReturn(staleDevice);
        service.hidDeviceDetached(detachEvent);

        boolean ok = service.syncPerCounterHidDisplaySettings(false);
        assertThat(ok).isFalse();
        verify(staleDevice, never()).write(any(), anyInt(), anyByte());

        ArgumentCaptor<CounterHidDisplayAckRequest> ackCaptor = ArgumentCaptor.forClass(CounterHidDisplayAckRequest.class);
        verify(qmsClient).acknowledgeCounterHidDisplayConfig(eq(3), ackCaptor.capture());
        assertThat(ackCaptor.getValue().isUsbConnected()).isFalse();
        assertThat(ackCaptor.getValue().isIdChangeApplied()).isFalse();
        assertThat(ackCaptor.getValue().isSettingsApplied()).isFalse();
    }

    @Test
    void writesSetIdDurationTextAndTestNumberAndAcksOnAttachedUsbDisplay() {
        GenericMapper mapper = mock(GenericMapper.class);
        QMSClient qmsClient = mock(QMSClient.class);
        ObjectMapper objectMapper = new ObjectMapper();
        CounterHIDDisplayService service = new CounterHIDDisplayService(mapper, qmsClient, objectMapper);
        service.updateCounterId(4);

        Counter counter = new Counter();
        counter.setId(4);
        counter.setDisplayId(1);
        counter.setDisplayType(DisplayType.DOT_MATRIX_HID);
        ResponseMessage counterResp = new ResponseMessage();
        counterResp.setSucceed(true);
        counterResp.setPayload(counter);
        when(qmsClient.getCounter(4)).thenReturn(counterResp);
        when(mapper.convertToDto(counter, Counter.class)).thenReturn(counter);

        CounterHidDisplayConfigDTO cfg = CounterHidDisplayConfigDTO.builder()
                .counterId(4)
                .currentDisplayId(1)
                .text("خوش آمدید")
                .onDurationSeconds(40)
                .configVersion(5L)
                .pendingCurrentDisplayId(1)
                .pendingNewDisplayId(7)
                .pendingTestNumber(88)
                .build();
        ResponseMessage cfgResp = new ResponseMessage();
        cfgResp.setSucceed(true);
        cfgResp.setPayload(cfg);
        when(qmsClient.getCounterHidDisplayConfig(4)).thenReturn(cfgResp);

        HidDevice liveDevice = mock(HidDevice.class);
        when(liveDevice.isVidPidSerial(0xc251, (short) 0x2201, null)).thenReturn(true);
        when(liveDevice.isOpen()).thenReturn(true);
        when(liveDevice.write(any(byte[].class), anyInt(), anyByte())).thenReturn(64);
        HidServices hidServices = mock(HidServices.class);
        when(hidServices.getAttachedHidDevices()).thenReturn(List.of(liveDevice));
        ReflectionTestUtils.setField(service, "handle", liveDevice);
        ReflectionTestUtils.setField(service, "hidServices", hidServices);

        boolean ok = service.syncPerCounterHidDisplaySettings(true);
        assertThat(ok).isTrue();

        ArgumentCaptor<CounterHidDisplayAckRequest> ackCaptor = ArgumentCaptor.forClass(CounterHidDisplayAckRequest.class);
        verify(qmsClient).acknowledgeCounterHidDisplayConfig(eq(4), ackCaptor.capture());
        CounterHidDisplayAckRequest ack = ackCaptor.getValue();
        assertThat(ack.isUsbConnected()).isTrue();
        assertThat(ack.isIdChangeApplied()).isTrue();
        assertThat(ack.getAppliedDisplayId()).isEqualTo(7);
        assertThat(ack.isSettingsApplied()).isTrue();
        assertThat(ack.isTestNumberApplied()).isTrue();
        assertThat(ack.getAppliedVersion()).isEqualTo(5L);
    }

    @Test
    void skipsBackgroundUsbAttachWhenAutoUpdateDisabledButAllowsManualAltUpTrigger() {
        GenericMapper mapper = mock(GenericMapper.class);
        QMSClient qmsClient = mock(QMSClient.class);
        ObjectMapper objectMapper = new ObjectMapper();
        CounterHIDDisplayService service = new CounterHIDDisplayService(mapper, qmsClient, objectMapper);
        service.updateCounterId(5);

        Counter counter = new Counter();
        counter.setId(5);
        counter.setDisplayId(2);
        counter.setDisplayType(DisplayType.DOT_MATRIX_HID);
        ResponseMessage counterResp = new ResponseMessage();
        counterResp.setSucceed(true);
        counterResp.setPayload(counter);
        when(qmsClient.getCounter(5)).thenReturn(counterResp);
        when(mapper.convertToDto(counter, Counter.class)).thenReturn(counter);

        CounterHidDisplayConfigDTO cfg = CounterHidDisplayConfigDTO.builder()
                .counterId(5)
                .currentDisplayId(2)
                .text("سلام")
                .onDurationSeconds(25)
                .configVersion(3L)
                .autoUpdate(false)
                .pendingManualSync(false)
                .build();
        ResponseMessage cfgResp = new ResponseMessage();
        cfgResp.setSucceed(true);
        cfgResp.setPayload(cfg);
        when(qmsClient.getCounterHidDisplayConfig(5)).thenReturn(cfgResp);

        HidDevice liveDevice = mock(HidDevice.class);
        when(liveDevice.isVidPidSerial(0xc251, (short) 0x2201, null)).thenReturn(true);
        when(liveDevice.isOpen()).thenReturn(true);
        when(liveDevice.write(any(byte[].class), anyInt(), anyByte())).thenReturn(64);
        HidServices hidServices = mock(HidServices.class);
        when(hidServices.getAttachedHidDevices()).thenReturn(List.of(liveDevice));
        ReflectionTestUtils.setField(service, "handle", liveDevice);
        ReflectionTestUtils.setField(service, "hidServices", hidServices);

        // Background USB attach with autoUpdate=false does NOT touch hardware or ACK
        boolean attachResult = service.syncPerCounterHidDisplaySettings(false, true);
        assertThat(attachResult).isFalse();
        verify(liveDevice, never()).write(any(), anyInt(), anyByte());
        verify(qmsClient, never()).acknowledgeCounterHidDisplayConfig(eq(5), any());

        // Manual trigger (Alt + Arrow Up) still writes duration (5 writes) + text (1 write) and ACKs
        boolean manualResult = service.applyDefaultSettingsOnCounterHIDDotMatrixDisplay();
        assertThat(manualResult).isTrue();
        verify(liveDevice, times(6)).write(any(), anyInt(), anyByte());
        verify(qmsClient).acknowledgeCounterHidDisplayConfig(eq(5), any());
    }
}
