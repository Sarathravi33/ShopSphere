package com.shopsphere.catalogservice;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;

/**
 * Entry point for catalog-service (Phase 1). Registers with Eureka
 * ({@code @EnableDiscoveryClient}) and pulls shared/service-specific config from
 * config-server on startup (see {@code application.yml}'s {@code spring.config.import}).
 * Swagger UI is available at {@code /swagger-ui/index.html} once running.
 */
@EnableDiscoveryClient
@SpringBootApplication
public class CatalogServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(CatalogServiceApplication.class, args);
    }
}
