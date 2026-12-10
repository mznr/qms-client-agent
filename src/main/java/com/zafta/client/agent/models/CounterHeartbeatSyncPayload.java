package com.zafta.client.agent.models;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class CounterHeartbeatSyncPayload {
    private int counterId;
    private long hidConfigVersion;
    private boolean hasPendingHidSync;
    private boolean hasPendingIdChange;
    private boolean hasPendingTestDisplay;
}
