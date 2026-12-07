package com.zafta.client.agent.models.counter;


import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

@Data
@AllArgsConstructor
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class Counter implements Serializable {


    private int id;
    private int displayId;
    private String agentClientPublicId;
    private String agentClientId;
    private boolean state;
    private String ip;
    private boolean ipRestricted;
//    private List<QueueEntityWrapper> queues = new ArrayList<>();
//    private List<OnlineQueueEntity> onlineQueues = new ArrayList<>();
    private DisplayType displayType;
    private CounterType counterType;
    private String[] serviceTitles;

    /*private int id;
    private int queueId = -1;
    private int displayId;
    private int userId;
    private String username;
    private boolean state;

    private DisplayType displayType;

    private CounterType counterType;

    private int lastInvokedNumber = -1;
    private boolean waitingForNumber;
    private CounterConnectionState connectionState;*/

}
