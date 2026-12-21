package com.zafta.client.agent.schedules;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

public class BlinkTimeoutSchedule {
    private final ScheduledExecutorService scheduler;
    private final TimeoutCallBack timeoutCallBack;
    private ScheduledFuture<?> pendingTask;

    public BlinkTimeoutSchedule(TimeoutCallBack timeoutCallBack) {
        this.timeoutCallBack = timeoutCallBack;
        this.scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "qms-blink-timeout");
            t.setDaemon(true);
            return t;
        });
    }

    public synchronized void restart(int stayOnDuration) {
        if (pendingTask != null) {
            pendingTask.cancel(false);
        }
        long delayMs = Math.max(0L, stayOnDuration);
        pendingTask = scheduler.schedule(timeoutCallBack::timesup, delayMs, TimeUnit.MILLISECONDS);
    }

    public synchronized void stop() {
        if (pendingTask != null) {
            pendingTask.cancel(false);
            pendingTask = null;
        }
        scheduler.shutdownNow();
    }
}
