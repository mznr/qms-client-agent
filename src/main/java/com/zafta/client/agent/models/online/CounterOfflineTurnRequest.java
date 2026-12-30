package com.zafta.client.agent.models.online;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class CounterOfflineTurnRequest {

    public enum ActionMode {
        START_SERVING,
        MARK_COMPLETED,
        ISSUE_QUEUE_NUMBER
    }

    private int counterId;
    private String turnRefCode;
    private String nationalId;
    private String serviceId;
    private ActionMode mode;
}
