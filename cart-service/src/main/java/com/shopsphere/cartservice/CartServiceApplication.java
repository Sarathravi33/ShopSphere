package com.shopsphere.cartservice;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;

/**
 * Entry point for cart-service (Phase 2). Registers with Eureka and pulls config from
 * config-server, same as every other domain service. Swagger UI is available at
 * {@code /swagger-ui/index.html} once running.
 */
@EnableDiscoveryClient
@SpringBootApplication
public class CartServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(CartServiceApplication.class, args);
    }
}
