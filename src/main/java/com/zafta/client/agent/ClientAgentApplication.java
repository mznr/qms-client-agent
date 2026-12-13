package com.zafta.client.agent;

import com.zafta.client.agent.system.RuntimeIntegrityGuard;
import com.zafta.client.agent.system.SingleInstanceLock;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.ConfigurableApplicationContext;

@SpringBootApplication
@EnableFeignClients
public class ClientAgentApplication {

    private static volatile ConfigurableApplicationContext context;

    public static void main(String[] args) {
        RuntimeIntegrityGuard.enforceOnBootstrap();
        SingleInstanceLock.configureWritableLogPath();
        context = SpringApplication.run(ClientAgentApplication.class, args);
    }

    public static ConfigurableApplicationContext getContext() {
        return context;
    }
}
