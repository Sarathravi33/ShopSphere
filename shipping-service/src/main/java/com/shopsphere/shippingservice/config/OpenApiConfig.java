package com.shopsphere.shippingservice.config;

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
    public OpenAPI shippingServiceOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("ShopSphere Shipping Service API")
                        .version("v1")
                        .description("""
                                The Saga's final step, run asynchronously: a @KafkaListener consumes \
                                shipment-requests (explicit concurrency, exponential-backoff retry, a \
                                dead-letter-topic for exhausted retries, and a distinct business-level \
                                SHIPMENT_FAILED event so order-service's Saga can compensate — a DLT alone \
                                doesn't drive that). See docs/adr/0019.""")
                        .contact(new Contact().name("ShopSphere").url("https://github.com/Sarathravi33/ShopSphere")));
    }
}
