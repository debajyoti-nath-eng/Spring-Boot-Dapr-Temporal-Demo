package com.example.lending.dapr;

import io.dapr.client.DaprClient;
import io.dapr.client.DaprClientBuilder;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

/**
 * One jar, four Dapr apps. The Spring profile picks which controllers load:
 * loan (8081), credit (8082), notification (8083) or workflow (8084).
 * Each app runs next to its own daprd sidecar, started by "dapr run".
 */
@SpringBootApplication
public class DaprDemoApplication {

    public static void main(String[] args) {
        SpringApplication.run(DaprDemoApplication.class, args);
    }

    /** Talks to the local sidecar on DAPR_GRPC_PORT / DAPR_HTTP_PORT (set by "dapr run"). */
    @Bean(destroyMethod = "close")
    DaprClient daprClient() {
        return new DaprClientBuilder().build();
    }
}
