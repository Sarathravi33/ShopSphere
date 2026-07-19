package com.shopsphere.inventoryservice.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Swagger/OpenAPI document metadata — see catalog-service's {@code OpenApiConfig} for
 * the same pattern. Reachable at {@code /swagger-ui/index.html} and
 * {@code /v3/api-docs}.
 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI inventoryServiceOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("ShopSphere Inventory Service API")
                        .version("v1")
                        .description("""
                                Authoritative stock counts per SKU. The decrement endpoint is the one that \
                                matters: it's backed by a pessimistic DB row lock (not the JVM-local \
                                synchronized block that looks like it should work but doesn't across \
                                multiple service instances) behind a ReentrantLock-based fail-fast \
                                admission gate. See docs/adr/0009 and docs/adr/0010.""")
                        .contact(new Contact().name("ShopSphere").url("https://github.com/Sarathravi33/ShopSphere")));
    }
}
