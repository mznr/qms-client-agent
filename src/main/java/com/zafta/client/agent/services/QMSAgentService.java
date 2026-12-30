package com.zafta.client.agent.services;

import tools.jackson.databind.ObjectMapper;
import com.github.kwhat.jnativehook.GlobalScreen;
import com.github.kwhat.jnativehook.NativeHookException;
import com.github.kwhat.jnativehook.dispatcher.VoidDispatchService;
import com.github.kwhat.jnativehook.keyboard.NativeKeyEvent;
import com.github.kwhat.jnativehook.keyboard.NativeKeyListener;
import com.zafta.client.agent.MyGuiApp;
import com.zafta.client.agent.config.AgentRuntimeSettingsService;
import com.zafta.client.agent.feign.QMSClient;
import com.zafta.client.agent.interfaces.StatusCodes;
import com.zafta.client.agent.models.*;
import com.zafta.client.agent.models.counter.Counter;
import com.zafta.client.agent.models.counter.DisplayType;
import com.zafta.client.agent.models.online.CounterOfflineTurnRequest;
import com.zafta.client.agent.models.online.CounterOfflineTurnResult;
import com.zafta.client.agent.models.online.OnlineServiceOption;
import com.zafta.client.agent.models.online.OnlineTurnLookupItem;
import tools.jackson.core.type.TypeReference;
import com.zafta.client.agent.schedules.TimeoutSchedule;
import com.zafta.client.agent.system.AppMetadata;
import com.zafta.client.agent.ui.AppNotifier;
import feign.FeignException;
import feign.RetryableException;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.awt.*;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

@Service
@RequiredArgsConstructor
public class QMSAgentService implements NativeKeyListener, StatusCodes {
    private static final Logger LOGGER = LoggerFactory.getLogger(QMSAgentService.class);

    private final CounterHIDDisplayService hidLedCounterDisplayService;

    static {
        System.setProperty("java.awt.headless", "false");
    }
    private final QMSClient qmsClient;
    private final ObjectMapper objectMapper;
    private final AgentTokenService agentTokenService;

    private volatile int counterId = 1;


    /*
    Group 1 of Combined functional keys:
        1) CTRL + ->            = Invoke Next
        2) CTRL + UP            = Recall Last Invoked Number
        3) CTRL + DOWN          = Toggle Waiting State for the counter
        4) CTRL + LEFT          = Get Number of Waiting People In Queue
    */
    private volatile boolean MASK_CONTROL = false;
    private volatile boolean MASK_ARROW_RIGHT = false;
    private volatile boolean MASK_ARROW_LEFT = false;
    private volatile boolean MASK_ARROW_UP = false;
    private volatile boolean MASK_ARROW_DOWN = false;



    /*
    Group 2 of Combined functional keys:
        1) ALT + ->            =
        2) ALT + UP            = Apply Dot-matrix Counter Display settings
        3) ALT + DOWN + xxx    = Invoke a specific Number (xxx)
        4) ALT + LEFT          =
        5) ALT + F1            =
        6) ALT + F2            =
    */
    private volatile boolean MASK_ALT = false;
    /*private static boolean MASK_F1 = false;
    private static boolean MASK_F2 = false;*/

    private volatile boolean startGettingNumber;
    private volatile String numberStr = "";

    private TimeoutSchedule timeoutSchedule;
    private Clock clock = Clock.systemUTC();
    private volatile AppNotifier.ConnectionStatus connectionStatus = AppNotifier.ConnectionStatus.UNINITIALIZED;
    private volatile boolean hasConnectedOnce = false;
    private int consecutiveConnectivityFailures = 0;
    private Instant lastSuccessfulContactAt = Instant.EPOCH;
    private final Object connectionLock = new Object();
    private volatile ScheduledExecutorService heartbeatExecutor;

    @Autowired(required = false)
    public void setRuntimeSettingsService(AgentRuntimeSettingsService runtimeSettingsService) {
        if (runtimeSettingsService != null && runtimeSettingsService.getCounterId() > 0) {
            this.counterId = runtimeSettingsService.getCounterId();
        }
    }

    public void reloadRuntimeConfiguration(int newCounterId, boolean resetConnectivityState) {
        if (newCounterId > 0) {
            if (this.counterId != newCounterId) {
                AppNotifier.clearCounterDisplayInfo();
            }
            this.counterId = newCounterId;
        }
        if (resetConnectivityState) {
            synchronized (connectionLock) {
                this.consecutiveConnectivityFailures = 0;
            }
        }
        ScheduledExecutorService exec = this.heartbeatExecutor;
        if (exec != null && !exec.isShutdown()) {
            exec.execute(this::sendHeartbeat);
        }
    }

    public int getCounterId() {
        return this.counterId;
    }

    public java.util.List<OnlineTurnLookupItem> lookupOnlineTurns(String query) {
        if (!ensureAuthenticatedForShortcut()) {
            throw new IllegalStateException("احراز هویت باجه برقرار نیست");
        }
        String normalized = normalizeCounterInput(query);
        ResponseMessage resp = qmsClient.lookupOnlineTurns(normalized);
        markServerConnected();
        if (resp == null || !resp.isSucceed() || resp.getPayload() == null) {
            return java.util.Collections.emptyList();
        }
        return objectMapper.convertValue(resp.getPayload(), new TypeReference<java.util.List<OnlineTurnLookupItem>>() {});
    }

    public java.util.List<OnlineServiceOption> listOnlineServices() {
        if (!ensureAuthenticatedForShortcut()) {
            return java.util.Collections.emptyList();
        }
        ResponseMessage resp = qmsClient.listOnlineServices(this.counterId);
        markServerConnected();
        if (resp == null || !resp.isSucceed() || resp.getPayload() == null) {
            return java.util.Collections.emptyList();
        }
        return objectMapper.convertValue(resp.getPayload(), new TypeReference<java.util.List<OnlineServiceOption>>() {});
    }

    public CounterOfflineTurnResult submitOfflineTurnAction(CounterOfflineTurnRequest request) {
        if (!ensureAuthenticatedForShortcut()) {
            throw new IllegalStateException("احراز هویت باجه برقرار نیست");
        }
        request.setCounterId(this.counterId);
        if (request.getTurnRefCode() != null) {
            request.setTurnRefCode(normalizeCounterInput(request.getTurnRefCode()));
        }
        if (request.getNationalId() != null) {
            request.setNationalId(normalizeCounterInput(request.getNationalId()));
        }
        ResponseMessage resp = qmsClient.submitCounterOfflineTurnAction(request);
        markServerConnected();
        if (resp == null || !resp.isSucceed() || resp.getPayload() == null) {
            String msg = resp != null && resp.getContent() != null ? resp.getContent() : "خطا در ثبت اطلاعات نوبت";
            throw new IllegalStateException(msg);
        }
        return objectMapper.convertValue(resp.getPayload(), CounterOfflineTurnResult.class);
    }

    public boolean completeCurrentTurn() {
        if (!ensureAuthenticatedForShortcut()) {
            throw new IllegalStateException("احراز هویت باجه برقرار نیست");
        }
        ResponseMessage resp = qmsClient.completeCurrentTurn(this.counterId);
        markServerConnected();
        if (resp == null || !resp.isSucceed()) {
            String msg = resp != null && resp.getContent() != null ? resp.getContent() : "تکمیل نوبت جاری ناموفق بود";
            throw new IllegalStateException(msg);
        }
        boolean done = resp.getPayload() != null && objectMapper.convertValue(resp.getPayload(), Boolean.class);
        if (done) {
            showNotification("نوبت جاری با موفقیت به عنوان تکمیل‌شده ثبت شد.", TrayIcon.MessageType.INFO);
        }
        return done;
    }

    public static String normalizeCounterInput(String input) {
        if (input == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c >= '\u06F0' && c <= '\u06F9') {
                sb.append((char) ('0' + (c - '\u06F0')));
            } else if (c >= '\u0660' && c <= '\u0669') {
                sb.append((char) ('0' + (c - '\u0660')));
            } else {
                sb.append(c);
            }
        }
        return sb.toString().trim();
    }

    public static boolean isValidIranianNationalId(String raw) {
        String normalized = normalizeCounterInput(raw).replaceAll("[\\s-]+", "");
        if (!normalized.matches("\\d{10}")) {
            return false;
        }
        if (normalized.chars().distinct().count() == 1) {
            return false;
        }
        int check = normalized.charAt(9) - '0';
        int sum = 0;
        for (int i = 0; i < 9; i++) {
            sum += (normalized.charAt(i) - '0') * (10 - i);
        }
        int rem = sum % 11;
        return rem < 2 ? check == rem : check == (11 - rem);
    }

    void setClockForTesting(Clock clock) {
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    @EventListener(ApplicationReadyEvent.class)
    public void performSomeInitializingStuff() throws NativeHookException {

        GlobalScreen.setEventDispatcher(new VoidDispatchService());
        GlobalScreen.registerNativeHook();
        GlobalScreen.addNativeKeyListener(this);

        timeoutSchedule = new TimeoutSchedule(this::resetAllKeys);
        timeoutSchedule.restart();

        startHeartbeat();

        LOGGER.info("Zafta QMS Agent is UP and Running");
    }

    public void startHeartbeat() {
        ScheduledExecutorService executorService = Executors.newSingleThreadScheduledExecutor();
        this.heartbeatExecutor = executorService;
        // Schedule the heartbeat task to run every 10 seconds (adjust as needed)
        executorService.scheduleAtFixedRate(this::sendHeartbeat, 0, 5, TimeUnit.SECONDS);
    }

    @jakarta.annotation.PreDestroy
    public void cleanup() {
        if (heartbeatExecutor != null) {
            heartbeatExecutor.shutdownNow();
        }
        if (timeoutSchedule != null) {
            timeoutSchedule.stop();
        }
        try {
            GlobalScreen.removeNativeKeyListener(this);
            GlobalScreen.unregisterNativeHook();
        } catch (Exception ex) {
            LOGGER.debug("Native hook unregister warning: {}", ex.getMessage());
        }
    }

    void sendHeartbeat() {
        String token = agentTokenService.getValidAccessToken();
        if (token == null || token.isBlank()) {
            probeServerHealthWhenUnauthenticated();
            return;
        }
        sendAuthenticatedHeartbeat();
    }

    private void sendAuthenticatedHeartbeat() {
        try {
            ResponseMessage heartbeatResponse = qmsClient.updateHeartbeat(counterId);
            markServerConnected();
            if (heartbeatResponse != null
                    && heartbeatResponse.isSucceed()
                    && heartbeatResponse.getPayload() != null) {
                CounterHeartbeatSyncPayload syncPayload = objectMapper.convertValue(
                        heartbeatResponse.getPayload(),
                        CounterHeartbeatSyncPayload.class
                );
                if (syncPayload != null) {
                    AppNotifier.updateBranchOnlineEnabled(syncPayload.isBranchOnlineEnabled());
                    AppNotifier.updateCounterDisplayInfo(
                            syncPayload.getDisplayType(),
                            syncPayload.getCurrentDisplayId()
                    );
                    hidLedCounterDisplayService.handleHeartbeatSync(syncPayload);
                }
            }
        } catch (FeignException ex) {
            if (!isConnectivityFailure(ex)) {
                if (ex.status() == 401 || ex.status() == 403) {
                    recordConfirmedReachabilityOnly();
                } else {
                    markServerConnected();
                }
                LOGGER.debug("Heartbeat reached server but returned HTTP {} for counter {}", ex.status(), counterId);
            } else {
                handleConnectivityFailure(ex.getMessage());
            }
        } catch (Exception ex) {
            handleConnectivityFailure(ex.getMessage());
        }
    }

    private void probeServerHealthWhenUnauthenticated() {
        try {
            ResponseMessage health = qmsClient.checkHealth();
            if (health != null && health.isSucceed()) {
                recordConfirmedReachabilityOnly();
                if (agentTokenService.getAuthStatus() == AppNotifier.AuthStatus.NETWORK_ERROR) {
                    agentTokenService.clearNetworkErrorCooldown();
                    String recoveredToken = agentTokenService.getValidAccessToken();
                    if (recoveredToken != null && !recoveredToken.isBlank()) {
                        sendAuthenticatedHeartbeat();
                    }
                }
                return;
            }
            handleConnectivityFailure("Unexpected response from QMS health probe");
        } catch (Exception ex) {
            if (!isConnectivityFailure(ex)) {
                recordConfirmedReachabilityOnly();
                LOGGER.debug("Health probe reached server with HTTP error for counter {}: {}", counterId, ex.getMessage());
                return;
            }
            handleConnectivityFailure(ex.getMessage());
        }
    }

    private void markServerConnected() {
        recordConfirmedReachabilityOnly();
        agentTokenService.markServerConnectedAndTokenActive();
    }

    private void recordConfirmedReachabilityOnly() {
        recordConnectionState(AppNotifier.ConnectionStatus.CONNECTED, clock.instant());
    }

    private void handleConnectivityFailure(String reason) {
        Instant now = clock.instant();
        int failureThreshold = agentTokenService.getDisconnectFailureThreshold();
        Duration graceDuration = Duration.ofSeconds(agentTokenService.getDisconnectGraceSeconds());

        boolean shouldMarkDisconnected;
        int currentFailures;
        long elapsedSeconds;
        synchronized (connectionLock) {
            consecutiveConnectivityFailures++;
            currentFailures = consecutiveConnectivityFailures;
            elapsedSeconds = lastSuccessfulContactAt.equals(Instant.EPOCH)
                    ? graceDuration.getSeconds()
                    : Math.max(0L, Duration.between(lastSuccessfulContactAt, now).getSeconds());

            if (connectionStatus == AppNotifier.ConnectionStatus.UNINITIALIZED) {
                shouldMarkDisconnected = true;
            } else if (connectionStatus == AppNotifier.ConnectionStatus.DISCONNECTED) {
                shouldMarkDisconnected = false;
            } else {
                shouldMarkDisconnected = currentFailures >= failureThreshold
                        && !Duration.between(lastSuccessfulContactAt, now).minus(graceDuration).isNegative();
            }
        }

        if (!shouldMarkDisconnected) {
            LOGGER.debug("Transient connectivity failure ({}/{}, {}s/{}s grace) for counter {}; keeping CONNECTED: {}",
                    currentFailures, failureThreshold, elapsedSeconds, graceDuration.getSeconds(), counterId, reason);
            return;
        }

        LOGGER.debug("Server connectivity failure threshold reached for counter {}: {}", counterId, reason);
        recordConnectionState(AppNotifier.ConnectionStatus.DISCONNECTED, now);
        agentTokenService.markServerDisconnected();
    }

    private void recordConnectionState(AppNotifier.ConnectionStatus newStatus, Instant timestamp) {
        boolean notifyDisconnect = false;
        boolean notifyReconnect = false;
        synchronized (connectionLock) {
            if (newStatus == AppNotifier.ConnectionStatus.CONNECTED) {
                consecutiveConnectivityFailures = 0;
                lastSuccessfulContactAt = timestamp;
            }
            AppNotifier.ConnectionStatus previous = this.connectionStatus;
            if (previous == newStatus) {
                return;
            }
            this.connectionStatus = newStatus;
            if (newStatus == AppNotifier.ConnectionStatus.CONNECTED) {
                if (hasConnectedOnce && previous == AppNotifier.ConnectionStatus.DISCONNECTED) {
                    notifyReconnect = true;
                }
                hasConnectedOnce = true;
            } else if (newStatus == AppNotifier.ConnectionStatus.DISCONNECTED && hasConnectedOnce) {
                notifyDisconnect = true;
            }
        }
        AppNotifier.updateConnectionStatus(newStatus);
        if (notifyDisconnect) {
            AppNotifier.notify(
                    "قطع ارتباط با سرور",
                    "ارتباط با سرور سامانه نوبت‌دهی قطع شد.",
                    TrayIcon.MessageType.WARNING
            );
        } else if (notifyReconnect) {
            AppNotifier.notify(
                    "برقراری ارتباط با سرور",
                    "ارتباط با سرور سامانه نوبت‌دهی برقرار شد.",
                    TrayIcon.MessageType.INFO
            );
        }
    }

    static boolean isConnectivityFailure(Throwable ex) {
        if (ex instanceof RetryableException re) {
            int status = re.status();
            return status <= 0 || isGatewayUnavailableStatus(status);
        }
        if (ex instanceof FeignException fe) {
            int status = fe.status();
            return status <= 0 || isGatewayUnavailableStatus(status);
        }
        return ex instanceof IOException;
    }

    private static boolean isGatewayUnavailableStatus(int status) {
        return status == 502 || status == 503 || status == 504;
    }

    private boolean ensureAuthenticatedForShortcut() {
        String token = agentTokenService.getValidAccessToken();
        if (token != null && !token.isBlank()) {
            return true;
        }
        AppNotifier.AuthStatus status = agentTokenService.getAuthStatus();
        LOGGER.warn("Counter {} shortcut skipped because agent authentication is not ready (status={})",
                counterId, status);
        if (status == AppNotifier.AuthStatus.MISSING_CREDENTIALS) {
            showNotification("اعتبارنامه کلاینت باجه تنظیم نشده است.", TrayIcon.MessageType.ERROR);
        } else if (status == AppNotifier.AuthStatus.AUTH_REJECTED) {
            showNotification("احراز هویت باجه برقرار نیست. لطفاً اعتبارنامه باجه را بررسی کنید.",
                    TrayIcon.MessageType.ERROR);
        } else {
            showNotification("امکان ارتباط با سرور سامانه وجود ندارد.", TrayIcon.MessageType.ERROR);
        }
        return false;
    }

    void handleShortcutException(Exception ex) {
        if (!isConnectivityFailure(ex) && ex instanceof FeignException fe && fe.status() > 0) {
            int status = fe.status();
            if (status == 401 || status == 403) {
                recordConfirmedReachabilityOnly();
                LOGGER.warn("Counter {} request rejected with HTTP {} (status={})",
                        counterId, status, agentTokenService.getAuthStatus());
                return;
            }
            markServerConnected();
            if (status == 429) {
                LOGGER.warn("Counter {} request rate-limited (HTTP 429)", counterId);
                return;
            }
            if (status >= 500) {
                LOGGER.error("Counter {} request failed with server error HTTP {}: {}", counterId, status, ex.getMessage());
                showNotification("خطای داخلی سرور سامانه در پردازش درخواست.", TrayIcon.MessageType.ERROR);
                return;
            }
            LOGGER.warn("Counter {} request rejected with HTTP {}: {}", counterId, status, ex.getMessage());
            showNotification("درخواست نامعتبر است.", TrayIcon.MessageType.WARNING);
            return;
        }
        if (isConnectivityFailure(ex)) {
            handleConnectivityFailure(ex.getMessage());
            showNotification("امکان ارتباط با سرور سامانه وجود ندارد.", TrayIcon.MessageType.ERROR);
        } else {
            LOGGER.error("Counter {} request failed: {}", counterId, ex.getMessage());
        }
    }


    public void resetAllKeys(){
        //LOGGER.info("keys released");
        MASK_CONTROL = false;
        MASK_ALT = false;
        MASK_ARROW_RIGHT = false;
        MASK_ARROW_LEFT = false;
        MASK_ARROW_UP = false;
        MASK_ARROW_DOWN = false;
        startGettingNumber = false;
        numberStr = "";
        /*MASK_F1 = false;
        MASK_F2 = false;*/
    }


    @Override
    public void nativeKeyPressed(NativeKeyEvent e) {
        timeoutSchedule.restart();
        switch (e.getKeyCode()) {
            case NativeKeyEvent.VC_CONTROL -> MASK_CONTROL = true;
            case NativeKeyEvent.VC_ALT -> MASK_ALT = true;
            case NativeKeyEvent.VC_RIGHT -> MASK_ARROW_RIGHT = true;
            case NativeKeyEvent.VC_LEFT -> MASK_ARROW_LEFT = true;
            case NativeKeyEvent.VC_UP -> MASK_ARROW_UP = true;
            case NativeKeyEvent.VC_DOWN -> MASK_ARROW_DOWN = true;
            /*case NativeKeyEvent.VC_F1 -> MASK_F1 = true;
            case NativeKeyEvent.VC_F2 -> MASK_F2 = true;*/
        }


        //ToDo: do it in a better way
        if (MASK_CONTROL & MASK_ARROW_RIGHT) {
            if (!ensureAuthenticatedForShortcut()) {
                return;
            }
            try{
                ResponseMessage responseMessage = qmsClient.invokeNextFromQueue(counterId);
                markServerConnected();
                processResponse(responseMessage);
            }catch (Exception ex){
                handleShortcutException(ex);
            }

        }else if (MASK_CONTROL & MASK_ARROW_LEFT) {
            if (!ensureAuthenticatedForShortcut()) {
                return;
            }
            try {
                ResponseMessage responseMessage = qmsClient.getWaitingInQueueByCounterId(counterId);
                markServerConnected();
                if (!responseMessage.isSucceed()){
                    LOGGER.error(responseMessage.getContent());
                    return;
                }

                int waitingInQueue =
                        objectMapper.convertValue(
                                responseMessage.getPayload(),
                                Integer.class);

                showNotification( "تعداد افراد منتظر در صف: "+ waitingInQueue,TrayIcon.MessageType.INFO);
            } catch (Exception ex) {
                handleShortcutException(ex);
            }
        }else if (MASK_CONTROL & MASK_ARROW_UP) {
            if (!ensureAuthenticatedForShortcut()) {
                return;
            }
            try {
                ResponseMessage responseMessage = qmsClient.recallFromQueue(counterId);
                markServerConnected();
                processResponse(responseMessage);
            } catch (Exception ex) {
                handleShortcutException(ex);
            }
        }else if (MASK_CONTROL & MASK_ARROW_DOWN) {
            if (!ensureAuthenticatedForShortcut()) {
                return;
            }
            try {
                ResponseMessage responseMessage = qmsClient.toggleWaitingModeForCounter(counterId);
                markServerConnected();
                if (!responseMessage.isSucceed()){
                    LOGGER.error(responseMessage.getContent());
                    if(responseMessage.getStatusCode() == STATUS_CODE_ERROR_WAITING_MODE_NOT_ALLOWED){
                        showNotification( "به دلیل وجود صف، فعال کردن حالت انتظار ممکن نیست.",TrayIcon.MessageType.WARNING);
                    }else if(responseMessage.getStatusCode() == STATUS_CODE_ERROR_NO_QUEUE_IS_ASSIGNED_TO_COUNTER){
                        showNotification("صفی به این باجه تخصیص داده نشده است.",TrayIcon.MessageType.ERROR);
                    }
                    return;
                }

                boolean waitingState =
                        objectMapper.convertValue(
                                responseMessage.getPayload(),
                                Boolean.class);
                if(waitingState){
                    showNotification( "حالت انتظار برای این باجه فعال شد",TrayIcon.MessageType.INFO);
                }else {
                    showNotification( "حالت انتظار برای این باجه لغو شد",TrayIcon.MessageType.WARNING);
                }
            } catch (Exception ex) {
                handleShortcutException(ex);
            }
        }else if(MASK_ALT & MASK_ARROW_RIGHT){
            getQMSServerInfo();
        }else if(MASK_ALT & MASK_ARROW_UP){
            try {
                if(hidLedCounterDisplayService.applyDefaultSettingsOnCounterHIDDotMatrixDisplay()){
                    markServerConnected();
                    showNotification( "تنظیمات نمایشگر باجه با موفقیت اعمال شد",TrayIcon.MessageType.INFO);
                } else {
                    showNotification( "عدم اتصال نمایشگر HID یا عدم امکان اعمال تنظیمات",TrayIcon.MessageType.WARNING);
                }
            } catch (Exception ex) {
                handleShortcutException(ex);
            }
        }else if (MASK_ALT & MASK_ARROW_DOWN) {
            startGettingNumber = true;
        }

    }

    public void getQMSServerInfo(){
        if (!ensureAuthenticatedForShortcut()) {
            return;
        }
        try {
            ResponseMessage responseMessage = qmsClient.getApplicationInfo();
            markServerConnected();

            String notificationMessage;
            if (!responseMessage.isSucceed()){
                LOGGER.info(responseMessage.getContent());
                notificationMessage = "اطلاعاتی از سرور دریافت نشد.";
                showNotification(notificationMessage,TrayIcon.MessageType.WARNING);
                return;
            }

            ApplicationInfo applicationInfo =
                    objectMapper.convertValue(
                            responseMessage.getPayload(),
                            ApplicationInfo.class);

            notificationMessage = "سامانه نوبت دهی نسخه " + applicationInfo.getVersion() + "\n" +
                    "نرم افزار فراخوان باجه نسخه " + AppMetadata.getAppVersion() + "\n"
                    + applicationInfo.getDescription();
            LOGGER.info("QMS Server Info: {}", applicationInfo);

            showNotification(notificationMessage,TrayIcon.MessageType.INFO);
        } catch (Exception ex) {
            handleShortcutException(ex);
        }
    }

    public void processResponse(ResponseMessage responseMessage){
        String notificationMessage = "";
        if (!responseMessage.isSucceed()){
            LOGGER.info(responseMessage.getContent());
            if(responseMessage.getStatusCode() == STATUS_CODE_ERROR_NO_QUEUE_IS_ASSIGNED_TO_COUNTER){
                notificationMessage = notificationMessage + "صفی به این باجه تخصیص داده نشده است.";
                showNotification(notificationMessage,TrayIcon.MessageType.ERROR);
            }else if(responseMessage.getStatusCode() == STATUS_CODE_ERROR_NO_ONE_IN_QUEUE_TO_INVOKE){
               notificationMessage = notificationMessage + "هیچ فردی در صف نیست که فراخوانی شود.";
               showNotification(notificationMessage,TrayIcon.MessageType.WARNING);
           }else if(responseMessage.getStatusCode() == STATUS_CODE_ERROR_NO_ONE_HAS_BEEN_INVOKED_YET){
               notificationMessage = notificationMessage + "فردی برای فراخوانی مجدد وجود ندارد.";
               showNotification(notificationMessage,TrayIcon.MessageType.WARNING);
           }else if(responseMessage.getStatusCode() == STATUS_CODE_ERROR_REDIS_NOT_AVAIABLE){
                notificationMessage = notificationMessage + "اجزای سرور به طور کامل اجرا نشده اند.";
                showNotification(notificationMessage,TrayIcon.MessageType.ERROR);
            }else if(responseMessage.getStatusCode() == STATUS_CODE_ERROR_COUNTER_NOT_FOUND){
                notificationMessage = notificationMessage + "باجه با شناسه "+ counterId +" در سمت سامانه تعریف نشده است.";
                showNotification(notificationMessage,TrayIcon.MessageType.ERROR);
            }else {
               notificationMessage = notificationMessage + "بروز خطای ناشناخته";
               showNotification(notificationMessage,TrayIcon.MessageType.ERROR);
           }
            return;
        }
        

        InvokeNextResponse invokeNextResponse =
                objectMapper.convertValue(
                        responseMessage.getPayload(),
                        InvokeNextResponse.class);

        notificationMessage = notificationMessage + "شماره " + invokeNextResponse.getInvokedNumber() + " فراخوانی شد. ";
        LOGGER.info("Number {} invoked", invokeNextResponse.getInvokedNumber());

        Counter counter = hidLedCounterDisplayService.getCounterInfo();
        if(counter != null){
            if (counter.getDisplayType().equals(DisplayType.LED_BLINKING)){
                hidLedCounterDisplayService.startBlinking();
            } else if(counter.getDisplayType().equals(DisplayType.DOT_MATRIX_HID)) {
                hidLedCounterDisplayService.displayNumberOnMatrix(counter.getDisplayId(),invokeNextResponse.getInvokedNumber());
            }else if(counter.getDisplayType().equals(DisplayType.SEVEN_SEGMENT_HID)){
                hidLedCounterDisplayService.displayNumberOn7Segment(counter.getDisplayId(), invokeNextResponse.getInvokedNumber());
            }
        }

        int waitingInQueue = invokeNextResponse.getWaitingInQueue();
        if(waitingInQueue == 0){
            LOGGER.info("No one left waiting in queue.");
            notificationMessage = notificationMessage + "\n\nفرد دیگری در صف باقی نمانده است.";
        } else if(waitingInQueue == 1){
            LOGGER.info("There is {} left waiting in queue.", waitingInQueue);
            notificationMessage = notificationMessage + "\n\nتنها یک نفر دیگر در صف باقی مانده است.";
        } else if(waitingInQueue > 1){
            notificationMessage = notificationMessage + "\n\nتعداد " + waitingInQueue + " نفر دیگر در صف باقی مانده است.";
        }

        showNotification(notificationMessage,TrayIcon.MessageType.INFO);
    }

    public void showNotification(String notificationMessage, TrayIcon.MessageType notificationType){
        showNotification(
                "فراخوان باجه " + counterId + "\n",
                notificationMessage,
                notificationType
        );
    }

    public void showNotification(String caption, String message, TrayIcon.MessageType type) {
        AppNotifier.notify(caption, message, type);
    }

    /*public void showNotification(String caption, String notificationMessage, TrayIcon.MessageType notificationType){
        if (SystemTray.isSupported()) {
            MyGuiApp.displayTray(caption,
                    notificationMessage,
                    notificationType);
        } else {
            LOGGER.error("System tray not supported!");
        }
    }*/



    @Override
    public void nativeKeyReleased(NativeKeyEvent e) {
        switch (e.getKeyCode()) {
            case NativeKeyEvent.VC_CONTROL -> MASK_CONTROL = false;
            case NativeKeyEvent.VC_ALT -> MASK_ALT = false;
            case NativeKeyEvent.VC_RIGHT -> MASK_ARROW_RIGHT = false;
            case NativeKeyEvent.VC_LEFT -> MASK_ARROW_LEFT = false;
            case NativeKeyEvent.VC_UP -> MASK_ARROW_UP = false;
            case NativeKeyEvent.VC_DOWN -> MASK_ARROW_DOWN = false;
            /*case NativeKeyEvent.VC_F1 -> MASK_F1 = false;
            case NativeKeyEvent.VC_F2 -> MASK_F2 = false;*/
        }
    }

    public void nativeKeyTyped(NativeKeyEvent e) {
        if(startGettingNumber){
            // Just Numbers
            if (e.getRawCode() >= 48 && e.getRawCode() <= 57){
                numberStr = numberStr + e.getKeyChar();
            }
            if(numberStr.length() == 3){
                startGettingNumber = false;
                //ToDo: Handle Response as 301

                try {
                    if (ensureAuthenticatedForShortcut()) {
                        Counter counter = hidLedCounterDisplayService.getCounterInfo();
                        if(counter != null){
                            ResponseMessage responseMessage = qmsClient.invokeFromQueue(new InvocationRequest_new(
                                    counterId,
                                    counter.getDisplayId(),
                                    Integer.parseInt(numberStr)));
                            markServerConnected();
                            if (!responseMessage.isSucceed()){
                                LOGGER.info(responseMessage.getContent());
                                if(responseMessage.getStatusCode() == STATUS_CODE_ERROR_OUT_OF_RANGE_INVOKED_NUMBER){
                                    showNotification("شماره فراخوانی شده خارج از رنج مجاز است.",TrayIcon.MessageType.WARNING);
                                }else if(responseMessage.getStatusCode() == STATUS_CODE_ERROR_INVOKING_NUMBER_NOT_ALLOWED){
                                    showNotification("فراخوانی خارج از نوبت مجاز نیست.",TrayIcon.MessageType.WARNING);
                                }
                            }else {
                                LOGGER.info("Number {} invoked.", numberStr);
                                showNotification(  "شماره "+ numberStr + " فراخوانی شد.",TrayIcon.MessageType.INFO);
                            }
                        }
                    }
                } catch (Exception ex) {
                    handleShortcutException(ex);
                }

                numberStr = "";
                startGettingNumber = false;

            }
        }
    }

}
