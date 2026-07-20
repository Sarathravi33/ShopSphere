package com.shopsphere.notificationservice.config;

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
    public OpenAPI notificationServiceOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("ShopSphere Notification Service API")
                        .version("v1")
                        .description("""
                                Consumes order-events independently (choreography, not orchestration — \
                                see docs/adr/0023) across a 3-instance consumer group with cooperative-sticky \
                                rebalancing (docs/adr/0020), manual-ack + Redis-backed idempotency so a \
                                crash-before-ack redelivery never double-sends (docs/adr/0021), and fans out \
                                low-priority blasts across a virtual-thread-per-task executor, benchmarked \
                                against a bounded platform-thread pool (docs/adr/0022).""")
                        .contact(new Contact().name("ShopSphere").url("https://github.com/Sarathravi33/ShopSphere")));
    }
}
