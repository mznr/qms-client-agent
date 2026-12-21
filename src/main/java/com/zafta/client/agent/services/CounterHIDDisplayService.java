package com.zafta.client.agent.services;

import tools.jackson.databind.ObjectMapper;
import com.zafta.client.agent.config.AgentRuntimeSettingsService;
import com.zafta.client.agent.feign.QMSClient;
import com.zafta.client.agent.mappers.GenericMapper;
import com.zafta.client.agent.models.CounterDotMatrixDisplayConfig;
import com.zafta.client.agent.models.CounterHeartbeatSyncPayload;
import com.zafta.client.agent.models.CounterHidDisplayAckRequest;
import com.zafta.client.agent.models.CounterHidDisplayConfigDTO;
import com.zafta.client.agent.models.LEDBlinkingConfig;
import com.zafta.client.agent.models.ResponseMessage;
import com.zafta.client.agent.models.counter.Counter;
import com.zafta.client.agent.models.counter.CounterDisplayRequest;
import com.zafta.client.agent.models.counter.CounterUpdateRequest;
import com.zafta.client.agent.models.counter.DisplayType;
import com.zafta.client.agent.protocol.*;
import com.zafta.client.agent.schedules.BlinkTimeoutSchedule;
import com.zafta.client.agent.ui.AppNotifier;
import com.zafta.client.agent.utilities.BytesUtils;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import org.hid4java.*;
import org.hid4java.event.HidServicesEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Service
@RequiredArgsConstructor
public class CounterHIDDisplayService implements HidServicesListener {

    private static final Logger LOGGER = LoggerFactory.getLogger(CounterHIDDisplayService.class);
    private HidDevice handle = null;

    private final GenericMapper mapper;

    private final QMSClient qmsClient;
    private final ObjectMapper objectMapper;

    // Runtime counterId injected via AgentRuntimeSettingsService (hot-reloadable)
    private volatile int counterId = 1;

    private final Object hidLock = new Object();
    private volatile HidServices hidServices;
    private volatile String lastAttemptedSyncKey = "";
    private final ExecutorService hidSyncExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "hid-display-sync");
        t.setDaemon(true);
        return t;
    });

    @Autowired(required = false)
    public void setRuntimeSettingsService(AgentRuntimeSettingsService runtimeSettingsService) {
        if (runtimeSettingsService != null && runtimeSettingsService.getCounterId() > 0) {
            this.counterId = runtimeSettingsService.getCounterId();
        }
    }

    public void updateCounterId(int newCounterId) {
        if (newCounterId > 0) {
            this.counterId = newCounterId;
            this.lastAttemptedSyncKey = "";
            AppNotifier.clearCounterDisplayInfo();
        }
    }

    private BlinkTimeoutSchedule blinkTimeoutSchedule;

    private final int VENDOR_ID = 0xc251;
    private final short PRODUCT_ID = (short) 0x2201;

    @EventListener(ApplicationReadyEvent.class)
    private void executeExample() throws HidException {
        enumerateHIDDevices();
        Counter counter = getCounterInfo();
        if (counter == null) {
            return;
        }
        AppNotifier.updateCounterDisplayInfo(counter.getDisplayType(), counter.getDisplayId());
        if (
                !counter.getDisplayType().equals(DisplayType.LED_BLINKING) &&
                        !counter.getDisplayType().equals(DisplayType.DOT_MATRIX_HID) &&
                        !counter.getDisplayType().equals(DisplayType.SEVEN_SEGMENT_HID)
        ) {
            return;
        }

        /* ToDo: check if display type is blinking-led */
        /* it Turns the LED off */
        //if(counter.getDisplayType().equals(DisplayType.LED_BLINKING)) {
            blinkTimeoutSchedule = new BlinkTimeoutSchedule(this::TurnOff);
        //}


        //applyDefaultSettingsOnCounterHIDDotMatrixDisplay();

        //powerOnSelfTest();

    }


    @PreDestroy
    public void cleanup() {
        try {
            TurnOff();
        } catch (Exception ignored) {
        }
        if (blinkTimeoutSchedule != null) {
            blinkTimeoutSchedule.stop();
        }
        blinkingExecutor.shutdownNow();
        hidSyncExecutor.shutdownNow();
        synchronized (hidLock) {
            if (handle != null && handle.isOpen()) {
                try {
                    handle.close();
                } catch (Exception ignored) {
                }
            }
            handle = null;
        }
        if (hidServices != null) {
            try {
                hidServices.shutdown();
            } catch (Exception ignored) {
            }
        }
    }

    public void enumerateHIDDevices() {
        // Configure to use custom specification
        HidServicesSpecification hidServicesSpecification = new HidServicesSpecification();
        // Use the v0.7.0 manual start feature to get immediate attach events
        hidServicesSpecification.setAutoStart(false);

        // Get HID services using custom specification
        HidServices services = HidManager.getHidServices(hidServicesSpecification);
        this.hidServices = services;
        services.addHidServicesListener(this);

        // Manually start the services to get attachment event
        services.start();

        // Provide a list of attached devices
        synchronized (hidLock) {
            for (HidDevice hidDevice : services.getAttachedHidDevices()) {
                if (hidDevice.isVidPidSerial(VENDOR_ID, PRODUCT_ID, null)) {
                    handle = hidDevice;
                    handle.open();
                }
            }
        }

        if (handle == null) {
            LOGGER.warn("No Counter HID-type Display found.");
        }
    }

    public boolean isHidDisplayPhysicallyConnected() {
        synchronized (hidLock) {
            HidServices services = this.hidServices;
            if (services != null) {
                boolean foundInEnum = false;
                for (HidDevice attached : services.getAttachedHidDevices()) {
                    if (attached != null && attached.isVidPidSerial(VENDOR_ID, PRODUCT_ID, null)) {
                        foundInEnum = true;
                        if (handle == null || !handle.isOpen()) {
                            handle = attached;
                            handle.open();
                        }
                        break;
                    }
                }
                if (!foundInEnum) {
                    handle = null;
                    return false;
                }
            }
            return handle != null && handle.isOpen();
        }
    }

    public void powerOnSelfTest() {
        try {
            Counter counter = getCounterInfo();
            if (counter == null) {
                return;
            }
            if (counter.getDisplayType().equals(DisplayType.LED_BLINKING)) {
                startBlinking();
            }
        } catch (Exception e) {
            LOGGER.error("LED Display Self Test Failed");
        }
    }

    public Counter getCounterInfo() {
        try {
            ResponseMessage responseMessage = qmsClient.getCounter(counterId);
            if (!responseMessage.isSucceed()) {
                LOGGER.info(responseMessage.getContent());
                return null;
            }

            return mapper.convertToDto(responseMessage.getPayload(), Counter.class);
        } catch (Exception ignored) {
            return null;
        }
    }

    public void delay(int delay) {
        try {
            Thread.sleep(delay);
        } catch (InterruptedException e) {
            LOGGER.error(e.getMessage());
        }
    }

    public void handleHeartbeatSync(CounterHeartbeatSyncPayload payload) {
        if (payload == null || !payload.isHasPendingHidSync()) {
            return;
        }
        String syncKey = payload.getHidConfigVersion()
                + ":" + payload.isHasPendingManualSync()
                + ":" + payload.isHasPendingIdChange()
                + ":" + payload.isHasPendingTestDisplay();
        if (syncKey.equals(lastAttemptedSyncKey)) {
            return;
        }
        lastAttemptedSyncKey = syncKey;
        hidSyncExecutor.execute(() -> {
            try {
                syncPerCounterHidDisplaySettings(false, false);
            } catch (Exception ex) {
                LOGGER.warn("Background HID display sync failed for counter {}: {}", counterId, ex.getMessage());
            }
        });
    }

    public boolean applyDefaultSettingsOnCounterHIDDotMatrixDisplay() {
        this.lastAttemptedSyncKey = "";
        return syncPerCounterHidDisplaySettings(true, false);
    }

    public boolean syncPerCounterHidDisplaySettings(boolean manualTrigger) {
        return syncPerCounterHidDisplaySettings(manualTrigger, false);
    }

    boolean syncPerCounterHidDisplaySettings(boolean manualTrigger, boolean usbAttachTrigger) {
        Counter counter = getCounterInfo();
        if (counter == null) {
            return false;
        }
        AppNotifier.updateCounterDisplayInfo(counter.getDisplayType(), counter.getDisplayId());
        if (counter.getDisplayType() != DisplayType.DOT_MATRIX_HID) {
            return false;
        }

        CounterHidDisplayConfigDTO hidConfig = getCounterHidDisplayConfig();
        if (hidConfig == null) {
            return false;
        }

        boolean hasPendingIdChange = hidConfig.getPendingCurrentDisplayId() != null
                && hidConfig.getPendingNewDisplayId() != null;
        boolean hasPendingTest = hidConfig.getPendingTestNumber() != null;
        boolean shouldApplySettings = manualTrigger
                || hidConfig.isAutoUpdate()
                || hidConfig.isPendingManualSync();

        if (usbAttachTrigger && !shouldApplySettings && !hasPendingIdChange && !hasPendingTest) {
            LOGGER.info("Auto-update is disabled for counter {}; skipping background USB attach sync", counterId);
            return false;
        }

        if (!isHidDisplayPhysicallyConnected()) {
            LOGGER.warn("Counter {} DOT_MATRIX_HID USB display is not attached; skipping apply and keeping Redis displayId={}",
                    counterId, counter.getDisplayId());
            sendHidAck(CounterHidDisplayAckRequest.builder()
                    .appliedVersion(hidConfig.getConfigVersion())
                    .usbConnected(false)
                    .settingsApplied(false)
                    .idChangeApplied(false)
                    .testNumberApplied(false)
                    .errorMessage("نمایشگر USB HID به رایانه باجه متصل نیست.")
                    .build());
            return false;
        }

        boolean idChangeApplied = false;
        Integer appliedDisplayId = null;
        if (hasPendingIdChange) {
            int oldId = hidConfig.getPendingCurrentDisplayId();
            int targetId = hidConfig.getPendingNewDisplayId();
            LOGGER.info("Sending HID SetId command {} -> {} for counter {}", oldId, targetId, counterId);
            boolean idOk = setIdOnCounterDotMatrixDisplay(oldId, targetId);
            if (!idOk) {
                boolean stillConnected = isHidDisplayPhysicallyConnected();
                sendHidAck(CounterHidDisplayAckRequest.builder()
                        .appliedVersion(hidConfig.getConfigVersion())
                        .usbConnected(stillConnected)
                        .settingsApplied(false)
                        .idChangeApplied(false)
                        .testNumberApplied(false)
                        .errorMessage(stillConnected
                                ? "خطا در ارسال دستور تغییر شناسه به نمایشگر USB HID."
                                : "اتصال نمایشگر USB HID هنگام تغییر شناسه قطع شد.")
                        .build());
                return false;
            }
            idChangeApplied = true;
            appliedDisplayId = targetId;
            AppNotifier.updateCounterDisplayInfo(DisplayType.DOT_MATRIX_HID, appliedDisplayId);
            delay(500);
        }

        boolean settingsOk = true;
        if (shouldApplySettings) {
            boolean durationOk = setCounterDotMatrixDisplayOnDuration(hidConfig.getOnDurationSeconds());
            delay(500);
            boolean textOk = setTextOnCounterDotMatrixDisplay(hidConfig.getText());
            settingsOk = durationOk && textOk;
        }

        boolean testApplied = false;
        int effectiveDisplayId = appliedDisplayId != null ? appliedDisplayId : counter.getDisplayId();
        if (hasPendingTest && (!shouldApplySettings || settingsOk)) {
            delay(300);
            testApplied = displayNumberOnMatrix(effectiveDisplayId, hidConfig.getPendingTestNumber());
        }

        boolean reportedSettingsApplied = shouldApplySettings && settingsOk;
        sendHidAck(CounterHidDisplayAckRequest.builder()
                .appliedVersion(hidConfig.getConfigVersion())
                .usbConnected(true)
                .settingsApplied(reportedSettingsApplied)
                .idChangeApplied(idChangeApplied)
                .appliedDisplayId(appliedDisplayId)
                .testNumberApplied(testApplied)
                .errorMessage((shouldApplySettings && !settingsOk)
                        ? "خطا در ارسال متن یا مدت نمایش به نمایشگر USB HID."
                        : null)
                .build());

        if (manualTrigger && reportedSettingsApplied) {
            LOGGER.info("Applied per-counter HID display settings for counter {}", counterId);
        }
        return shouldApplySettings ? settingsOk : (idChangeApplied || testApplied);
    }

    public CounterHidDisplayConfigDTO getCounterHidDisplayConfig() {
        try {
            ResponseMessage responseMessage = qmsClient.getCounterHidDisplayConfig(counterId);
            if (responseMessage == null || !responseMessage.isSucceed() || responseMessage.getPayload() == null) {
                return null;
            }
            return objectMapper.convertValue(responseMessage.getPayload(), CounterHidDisplayConfigDTO.class);
        } catch (Exception ex) {
            LOGGER.warn("Failed to fetch per-counter HID config for counter {}: {}", counterId, ex.getMessage());
            return null;
        }
    }

    private void sendHidAck(CounterHidDisplayAckRequest ack) {
        try {
            qmsClient.acknowledgeCounterHidDisplayConfig(counterId, ack);
        } catch (Exception ex) {
            LOGGER.warn("Failed to acknowledge HID sync for counter {}: {}", counterId, ex.getMessage());
        }
    }

    public void updateCounter(CounterUpdateRequest request){
        ResponseMessage responseMessage = qmsClient.updateCounter(request);
        if (!responseMessage.isSucceed()){
            LOGGER.error(responseMessage.getContent());
        }else {
            LOGGER.info("Counter configurations successfully Updated on QMS");
        }
    }

    public boolean setTextOnCounterDotMatrixDisplay(String textToBeDisplayed) {
        if (!isHidDisplayPhysicallyConnected()) {
            LOGGER.error("Matrix Display is not Connected. Text wouldn't be set on it");
            return false;
        }
        synchronized (hidLock) {
            try {
                byte[] command = CounterDisplaySetTextCMDBuilder.buildCMDSetText(textToBeDisplayed);
                int written = handle.write(command, command.length, (byte) 0x03);
                if (written <= 0) {
                    LOGGER.error("USB write returned {} when setting text on counter dot-matrix display", written);
                    return false;
                }
                LOGGER.info("Counter display text successfully set to {}", textToBeDisplayed);
                return true;
            } catch (Exception e) {
                LOGGER.error("Error in setting text on counter dot-matrix display");
                return false;
            }
        }
    }

    public boolean setIdOnCounterDotMatrixDisplay(int oldId, int newId) {
        if (!isHidDisplayPhysicallyConnected()) {
            LOGGER.error("Matrix Display is not Connected. Id wouldn't be set on it");
            return false;
        }

        synchronized (hidLock) {
            try {
                for (int i = 0; i < 5; i++) {
                    byte[] command = CounterDisplaySetIdCMDBuilder.build(oldId, newId);
                    int written = handle.write(command, command.length, (byte) 0x03);
                    if (written <= 0) {
                        LOGGER.error("USB write returned {} when setting display ID {} -> {}", written, oldId, newId);
                        return false;
                    }
                    delay(300);
                }

                LOGGER.info("Counter display id command sent from {} to {}", oldId, newId);
                return true;
            } catch (Exception e) {
                LOGGER.error("Error in setting Id on counter dot-matrix display");
                return false;
            }
        }
    }

    public boolean setCounterDotMatrixDisplayOnDuration(int duration) {
        if (!isHidDisplayPhysicallyConnected()) {
            LOGGER.error("Matrix Display is not Connected. On-Duration wouldn't be set on it");
            return false;
        }

        synchronized (hidLock) {
            try {
                for (int i = 0; i < 5; i++) {
                    byte[] command = CounterDisplaySetOnDurationCMDBuilder.build(duration);
                    int written = handle.write(command, command.length, (byte) 0x03);
                    if (written <= 0) {
                        LOGGER.error("USB write returned {} when setting on-duration {}", written, duration);
                        return false;
                    }
                    delay(300);
                }
                LOGGER.info("Counter display on-duration (seconds) successfully set to : {}", duration);
                return true;
            } catch (Exception e) {
                LOGGER.error("Error in setting on-duration on counter dot-matrix display");
                return false;
            }
        }
    }

    public boolean displayNumberOnMatrix(int displayId, int invokedNumber) {
        if (!isHidDisplayPhysicallyConnected()) {
            LOGGER.warn("Counter Matrix Display is not Connected. ");
            return false;
        }
        synchronized (hidLock) {
            CounterDisplayRequest counterDisplayRequest = new CounterDisplayRequest(displayId, invokedNumber);
            byte[] bytes = new CounterDisplayCMDBuilder(counterDisplayRequest).build();
            for (int i = 0; i < 5; i++) {
                int written = handle.write(bytes, bytes.length, (byte) 0x03);
                if (written <= 0) {
                    LOGGER.warn("USB write returned {} when displaying number {}", written, invokedNumber);
                    return false;
                }
            }
            return true;
        }
    }

    public void displayNumberOn7Segment(int counterId, int invokedNumber) {
        if (handle == null) {
            throw new RuntimeException("7-Segment Display is not Connected.");
        }
        CounterDisplayRequest counterDisplayRequest = new CounterDisplayRequest(counterId, invokedNumber);
        byte[] bytes = new CounterDisplayCMDBuilder_7Segment(counterDisplayRequest).build();
        handle.write(bytes, bytes.length, (byte) 0x03);
    }

    public void TurnOn() {
        if (handle == null) {
            throw new RuntimeException("LED Display is not Connected.");
        }
        byte[] bytes = BytesUtils.toByteArray("315051525354555657");
        for (int i = 0; i < 5; i++) {
            handle.write(bytes, bytes.length, (byte) 0x03);
            delay(100);
        }

    }


    public void TurnOff() {
        if (handle == null) {
            throw new RuntimeException("LED Display is not Connected.");
        }
        byte[] bytes = BytesUtils.toByteArray("305051525354555657");
        for (int i = 0; i < 5; i++) {
            handle.write(bytes, bytes.length, (byte) 0x03);
            delay(100);
        }
    }

    private final ExecutorService blinkingExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "qms-hid-blink");
        t.setDaemon(true);
        return t;
    });

    public void startBlinking() {
        LEDBlinkingRunnable runnable = new LEDBlinkingRunnable();
        blinkingExecutor.execute(runnable);
    }

    public void blink(int numberOfBlinks, int delay) {
        if (handle == null) {
            throw new RuntimeException("LED Display is not Connected.");
        }

        for (int i = 0; i < numberOfBlinks; i++) {
            TurnOn();
            delay(delay);
            TurnOff();
            delay(delay);
        }

        TurnOn();
    }

    public CounterDotMatrixDisplayConfig getDotMatrixDisplayConfiguration() {
        ResponseMessage responseMessage = qmsClient.getDotMatrixDisplayConfiguration();
        if (!responseMessage.isSucceed()) {
            LOGGER.info(responseMessage.getContent());
            return null;
        }


        return objectMapper.convertValue(
                responseMessage.getPayload(),
                CounterDotMatrixDisplayConfig.class);
    }


    public LEDBlinkingConfig getBlinkingConfiguration() {
        ResponseMessage responseMessage = qmsClient.getBlinkingConfiguration();
        if (!responseMessage.isSucceed()) {
            LOGGER.info(responseMessage.getContent());
            return null;
        }


        return objectMapper.convertValue(
                responseMessage.getPayload(),
                LEDBlinkingConfig.class);
    }

    class LEDBlinkingRunnable implements Runnable {
        @Override
        public void run() {
            try {
                LEDBlinkingConfig ledBlinkingConfig = getBlinkingConfiguration();

                blink(
                        ledBlinkingConfig.getNumberOfBlinks(), //* 2
                        ledBlinkingConfig.getBlinkingInterval());
                blinkTimeoutSchedule.restart(ledBlinkingConfig.getStayOnDuration());
            } catch (RuntimeException e) {
                LOGGER.warn(e.getMessage());
            }
        }
    }


    @Override
    public void hidDeviceAttached(HidServicesEvent hidServicesEvent) {
        HidDevice hidDevice = hidServicesEvent.getHidDevice();
        if (hidDevice != null && hidDevice.isVidPidSerial(VENDOR_ID, PRODUCT_ID, null)) {
            LOGGER.info("Counter HID Display connected");
            synchronized (hidLock) {
                handle = hidDevice;
                handle.open();
            }
            lastAttemptedSyncKey = "";

            powerOnSelfTest();
            hidSyncExecutor.execute(() -> {
                try {
                    syncPerCounterHidDisplaySettings(false, true);
                } catch (Exception ex) {
                    LOGGER.warn("HID attach sync failed: {}", ex.getMessage());
                }
            });
        }
    }

    @Override
    public void hidDeviceDetached(HidServicesEvent hidServicesEvent) {
        HidDevice hidDevice = hidServicesEvent.getHidDevice();
        if (hidDevice != null && hidDevice.isVidPidSerial(VENDOR_ID, PRODUCT_ID, null)) {
            LOGGER.info("Counter HID Display Detached");
            synchronized (hidLock) {
                if (handle != null && handle.isOpen()) {
                    try {
                        handle.close();
                    } catch (Exception ignored) {
                    }
                }
                handle = null;
            }
        }
    }

    @Override
    public void hidFailure(HidServicesEvent hidServicesEvent) {

    }

    @Override
    public void hidDataReceived(HidServicesEvent hidServicesEvent) {

    }
}
