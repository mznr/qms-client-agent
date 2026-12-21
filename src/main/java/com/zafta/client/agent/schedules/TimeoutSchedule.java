package com.zafta.client.agent.schedules;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

public class TimeoutSchedule {
    private final ScheduledExecutorService scheduler;
    private final TimeoutCallBack timeoutCallBack;
    private ScheduledFuture<?> pendingTask;

    public TimeoutSchedule(TimeoutCallBack timeoutCallBack) {
        this.timeoutCallBack = timeoutCallBack;
        this.scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "qms-hotkey-timeout");
            t.setDaemon(true);
            return t;
        });
    }

    public synchronized void restart() {
        if (pendingTask != null) {
            pendingTask.cancel(false);
        }
        pendingTask = scheduler.schedule(timeoutCallBack::timesup, 3000, TimeUnit.MILLISECONDS);
    }

    public synchronized void stop() {
        if (pendingTask != null) {
            pendingTask.cancel(false);
            pendingTask = null;
        }
        scheduler.shutdownNow();
    }
}
