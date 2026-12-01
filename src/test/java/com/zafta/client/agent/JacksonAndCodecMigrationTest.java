package com.zafta.client.agent;

import com.zafta.client.agent.models.ApplicationInfo;
import com.zafta.client.agent.models.CounterDotMatrixDisplayConfig;
import com.zafta.client.agent.models.InvokeNextResponse;
import com.zafta.client.agent.models.LEDBlinkingConfig;
import com.zafta.client.agent.models.ResponseMessage;
import com.zafta.client.agent.utilities.BytesUtils;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class JacksonAndCodecMigrationTest {

    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    @Test
    void convertsQmsResponsePayloadsWithJackson3() {
        ResponseMessage invokeMsg = new ResponseMessage(
                true,
                1000,
                "ok",
                Map.of("queueId", 3, "invokedNumber", 104, "waitingInQueue", 5)
        );
        InvokeNextResponse invoke = objectMapper.convertValue(invokeMsg.getPayload(), InvokeNextResponse.class);
        assertThat(invoke.getQueueId()).isEqualTo(3);
        assertThat(invoke.getInvokedNumber()).isEqualTo(104);
        assertThat(invoke.getWaitingInQueue()).isEqualTo(5);

        LEDBlinkingConfig blink = objectMapper.convertValue(
                Map.of("numberOfBlinks", 4, "blinkingInterval", 250, "stayOnDuration", 10),
                LEDBlinkingConfig.class
        );
        assertThat(blink.getNumberOfBlinks()).isEqualTo(4);
        assertThat(blink.getBlinkingInterval()).isEqualTo(250);
        assertThat(blink.getStayOnDuration()).isEqualTo(10);

        CounterDotMatrixDisplayConfig matrix = objectMapper.convertValue(
                Map.of("defaultText", "Welcome", "defaultOnDurationSeconds", 15),
                CounterDotMatrixDisplayConfig.class
        );
        assertThat(matrix.getDefaultText()).isEqualTo("Welcome");
        assertThat(matrix.getDefaultOnDurationSeconds()).isEqualTo(15);

        ApplicationInfo appInfo = objectMapper.convertValue(
                Map.of("id", 1, "name", "QMS", "version", "2.2.8", "description", "Branch QMS"),
                ApplicationInfo.class
        );
        assertThat(appInfo.getVersion()).isEqualTo("2.2.8");
    }

    @Test
    void encodesUtf8HexViaCommonsCodec() {
        assertThat(BytesUtils.convertStringToUTF8EncodedHexString("AB")).isEqualTo("4142");
        assertThat(BytesUtils.toHexString(BytesUtils.toByteArray("315051"))).isEqualTo("315051");
    }
}
