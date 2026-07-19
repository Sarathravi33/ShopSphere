package com.shopsphere.pricingservice;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;

/**
 * Entry point for pricing-service (Phase 4). Registers with Eureka and pulls config
 * from config-server, same as every other domain service — even though this service
 * has no database, it still needs discovery/config for consistency and because a
 * real deployment would want centralized config for things like add-on fee amounts.
 * Swagger UI is available at {@code /swagger-ui/index.html} once running.
 */
@EnableDiscoveryClient
@SpringBootApplication
public class PricingServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(PricingServiceApplication.class, args);
    }
}
