package com.zafta.client.agent.models.online;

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
public class OnlineServiceOption {
    private String id;
    private String serviceId;
    private String title;
    private Integer queueId;
    private boolean assignedToCounter;

    public String getId() {
        return (id != null && !id.isBlank()) ? id : serviceId;
    }

    public void setServiceId(String serviceId) {
        this.serviceId = serviceId;
        if ((this.id == null || this.id.isBlank()) && serviceId != null && !serviceId.isBlank()) {
            this.id = serviceId;
        }
    }
}
