package com.zafta.client.agent.models;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class CounterHidDisplayAckRequest {
    private long appliedVersion;
    private boolean usbConnected;
    private boolean settingsApplied;
    private boolean idChangeApplied;
    private Integer appliedDisplayId;
    private boolean testNumberApplied;
    private String errorMessage;
}
