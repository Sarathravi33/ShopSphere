package com.shopsphere.inventoryservice;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;

/**
 * Entry point for inventory-service (Phase 3). Registers with Eureka and pulls config
 * from config-server, same as catalog-service. Swagger UI is available at
 * {@code /swagger-ui/index.html} once running.
 */
@EnableDiscoveryClient
@SpringBootApplication
public class InventoryServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(InventoryServiceApplication.class, args);
    }
}
