package com.zafta.client.agent.models;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.zafta.client.agent.models.counter.DisplayType;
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
    private DisplayType displayType;
    private Integer currentDisplayId;
    private long hidConfigVersion;
    @Builder.Default
    private boolean autoUpdate = true;
    private boolean hasPendingManualSync;
    private boolean hasPendingHidSync;
    private boolean hasPendingIdChange;
    private boolean hasPendingTestDisplay;
    private boolean branchOnlineEnabled;
}
