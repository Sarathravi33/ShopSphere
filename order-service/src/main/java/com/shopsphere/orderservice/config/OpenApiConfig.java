package com.shopsphere.orderservice.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Swagger/OpenAPI document metadata — same pattern as the other services.
 * Reachable at {@code /swagger-ui/index.html} and {@code /v3/api-docs}.
 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI orderServiceOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("ShopSphere Order Service API")
                        .version("v1")
                        .description("""
                                The centerpiece: an explicit Saga state machine (Reserve-Inventory -> \
                                Charge-Payment -> Create-Shipment, reverse-order compensation on failure), \
                                a transactional outbox publishing to Kafka (order-events, partitioned by \
                                customerId), a bounded ThreadPoolExecutor checkout fan-out to catalog/pricing/\
                                inventory, and a PriorityQueue-backed fulfillment dispatch for expedited \
                                orders. See docs/adr/0014 through 0017.""")
                        .contact(new Contact().name("ShopSphere").url("https://github.com/Sarathravi33/ShopSphere")));
    }
}
