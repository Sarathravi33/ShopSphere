package com.shopsphere.paymentservice.config;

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
    public OpenAPI paymentServiceOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("ShopSphere Payment Service API")
                        .version("v1")
                        .description("""
                                A simulated payment gateway behind a Resilience4j CircuitBreaker (fails fast \
                                once the gateway's own failure rate crosses threshold, instead of every \
                                caller hanging on a doomed call), and a fraud-check call isolated from the \
                                gateway call by two separate ThreadPoolBulkheads (a slow fraud-check vendor \
                                can never starve the gateway's own thread pool). See docs/adr/0018.""")
                        .contact(new Contact().name("ShopSphere").url("https://github.com/Sarathravi33/ShopSphere")));
    }
}
