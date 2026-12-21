package com.zafta.client.agent.config;

import com.zafta.client.agent.services.AgentTokenService;
import com.zafta.client.agent.ui.AppNotifier;
import feign.Request;
import feign.Response;
import feign.RetryableException;
import feign.codec.ErrorDecoder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.TrayIcon;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Handles HTTP 401/403 responses from QMS server by invalidating stale agent tokens
 * (allowing one Feign retry with a fresh RS256 token) and raising sanitized tray notifications.
 */
public class AgentErrorDecoder implements ErrorDecoder {

    private static final Logger LOGGER = LoggerFactory.getLogger(AgentErrorDecoder.class);

    private static final long NOTIFY_COOLDOWN_MS = 30_000L;

    private final AgentTokenService agentTokenService;
    private final ErrorDecoder defaultDecoder = new Default();
    private final ConcurrentHashMap<Integer, Long> lastNotifiedByStatus = new ConcurrentHashMap<>();

    private boolean shouldNotify(int status) {
        long now = System.currentTimeMillis();
        Long last = lastNotifiedByStatus.get(status);
        if (last != null && (now - last) < NOTIFY_COOLDOWN_MS) {
            return false;
        }
        lastNotifiedByStatus.put(status, now);
        return true;
    }

    public AgentErrorDecoder(AgentTokenService agentTokenService) {
        this.agentTokenService = agentTokenService;
    }

    @Override
    public Exception decode(String methodKey, Response response) {
        int status = response.status();
        Request request = response.request();

        if (status == 401) {
            if (agentTokenService.invalidateIfTokenPresent()) {
                LOGGER.warn("QMS server returned 401 for {} — invalidating cached agent token for refresh retry", methodKey);
                return new RetryableException(
                        status,
                        "Agent authentication required for " + methodKey,
                        request.httpMethod(),
                        System.currentTimeMillis() + 100L,
                        request
                );
            }
            LOGGER.warn("QMS server returned 401 for {} with no active agent token (status={})",
                    methodKey, agentTokenService.getAuthStatus());
        }

        if (status == 403) {
            LOGGER.error("QMS server denied access (403 Forbidden) for {}", methodKey);
            if (shouldNotify(403)) {
                AppNotifier.notify(
                        "عدم دسترسی",
                        "باجه مجاز به انجام این عملیات نیست (کد 403).",
                        TrayIcon.MessageType.ERROR
                );
            }
        }

        if (status == 429) {
            LOGGER.warn("QMS server rate-limited request (429 Too Many Requests) for {}", methodKey);
            if (shouldNotify(429)) {
                AppNotifier.notify(
                        "محدودیت درخواست",
                        "تعداد درخواست‌های ارسالی باجه بیش از حد مجاز است. لطفاً چند لحظه صبر کنید.",
                        TrayIcon.MessageType.WARNING
                );
            }
        }

        return defaultDecoder.decode(methodKey, response);
    }
}
