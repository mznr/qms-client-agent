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
public class CounterHidDisplayConfigDTO {
    private int counterId;
    private int currentDisplayId;
    private Integer previousDisplayId;
    private String text;
    private int onDurationSeconds;
    private long configVersion;
    private long appliedConfigVersion;
    private Integer pendingCurrentDisplayId;
    private Integer pendingNewDisplayId;
    private Integer pendingTestNumber;
    @Builder.Default
    private boolean autoUpdate = true;
    private boolean pendingManualSync;
    private String syncState;
    private String lastSyncError;
}
