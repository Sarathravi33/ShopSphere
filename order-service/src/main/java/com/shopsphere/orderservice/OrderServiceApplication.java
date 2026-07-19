package com.shopsphere.orderservice;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Entry point for order-service (Phase 5 — the centerpiece). Registers with Eureka,
 * pulls config from config-server, and enables {@code @Scheduled} for
 * {@code OutboxPoller}. Swagger UI is available at {@code /swagger-ui/index.html}
 * once running.
 */
@EnableDiscoveryClient
@EnableScheduling
@SpringBootApplication
public class OrderServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(OrderServiceApplication.class, args);
    }
}
