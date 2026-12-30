package com.zafta.client.agent.feign;

import com.zafta.client.agent.models.CounterHidDisplayAckRequest;
import com.zafta.client.agent.models.InvocationRequest_new;
import com.zafta.client.agent.models.ResponseMessage;
import com.zafta.client.agent.models.counter.CounterUpdateRequest;
import com.zafta.client.agent.models.online.CounterOfflineTurnRequest;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

@Component
@FeignClient(
        url = "${qms.server.url:http://localhost:6600}",
        name = "QMS-SERVICE",
        path = "/api/v1"
        // configuration = FeignResponseDecoderConfig.class
)
public interface QMSClient {

    @GetMapping("/qms/application/info")
    ResponseMessage getApplicationInfo();

    @GetMapping("/qms/application/health")
    ResponseMessage checkHealth();

    @GetMapping("/configs/led-blinking/blinkingConfig")
    ResponseMessage getBlinkingConfiguration();

    @GetMapping("/display-configs/get/dot-matrix-Config")
    ResponseMessage getDotMatrixDisplayConfiguration();

    @GetMapping("/display-configs/hid-counter/{counterId}")
    ResponseMessage getCounterHidDisplayConfig(@PathVariable(value = "counterId") int counterId);

    @PostMapping("/display-configs/hid-counter/{counterId}/ack")
    ResponseMessage acknowledgeCounterHidDisplayConfig(
            @PathVariable(value = "counterId") int counterId,
            @RequestBody CounterHidDisplayAckRequest ack);

    @GetMapping("/counters/getCounter/{counterId}")
    ResponseMessage getCounter(@PathVariable(value="counterId") int counterId);

    @PostMapping("/counters/updateCounter")
    ResponseMessage updateCounter(@RequestBody CounterUpdateRequest request);

    @GetMapping("/turns/getWaitingInQueueByCID/{counterId}")
    ResponseMessage getWaitingInQueueByCounterId(@PathVariable int counterId);

    @GetMapping("/turns/getWaitingInQueueByQID/{queueId}")
    ResponseMessage getWaitingInQueueByQueueId(@PathVariable int queueId);

    @GetMapping("/queues/getQueue/{queueId}")
    ResponseMessage getQueue(@PathVariable int queueId);

    @PostMapping("/turns/invokeNext/{counterId}")
    ResponseMessage invokeNextFromQueue(@PathVariable(value="counterId") int counterId);

    @PostMapping("/turns/recall/{counterId}")
    ResponseMessage recallFromQueue(@PathVariable(value="counterId") int counterId);

    @PostMapping("/turns/invoke")
    ResponseMessage invokeFromQueue(@RequestBody InvocationRequest_new invocationRequest);

    @PostMapping("/counters/toggleWaitingMode/{counterId}")
    ResponseMessage toggleWaitingModeForCounter(@PathVariable int counterId);

    @GetMapping("/qms/heartbeat/{counterId}")
    ResponseMessage updateHeartbeat(@PathVariable(value="counterId") int counterId);

    @GetMapping("/onlineTurns/lookup")
    ResponseMessage lookupOnlineTurns(@RequestParam("query") String query);

    @GetMapping("/onlineTurns/services")
    ResponseMessage listOnlineServices(@RequestParam(value = "counterId", required = false) Integer counterId);

    @PostMapping("/onlineTurns/counter/offline-action")
    ResponseMessage submitCounterOfflineTurnAction(@RequestBody CounterOfflineTurnRequest request);

    @PostMapping("/turns/completeCurrent/{counterId}")
    ResponseMessage completeCurrentTurn(@PathVariable("counterId") int counterId);
}