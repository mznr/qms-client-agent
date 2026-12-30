package com.zafta.client.agent.models.online;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalTime;

@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class CounterOfflineTurnResult {
    private String turnId;
    private String turnRefCode;
    private String nationalId;
    private String serviceId;
    private String serviceTitle;
    private LocalDate date;
    private LocalTime time;
    private int invocationNumber;
    private int counterId;
    private String status;
    private String verificationMode;
    private boolean printerFallbackUsed;
    private boolean queuedForCentralSync;
    @Builder.Default
    private boolean serviceHandledByThisCounter = true;
    private String message;
}
