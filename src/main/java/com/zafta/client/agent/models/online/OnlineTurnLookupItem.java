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
public class OnlineTurnLookupItem {
    private String turnId;
    private String turnRefCode;
    private LocalDate date;
    private LocalTime time;
    private String nationalId;
    private String serviceId;
    private String serviceTitle;
    private int invocationNumber;
    private String status;
}
