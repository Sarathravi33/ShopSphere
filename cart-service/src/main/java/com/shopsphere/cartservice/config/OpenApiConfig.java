package com.shopsphere.cartservice.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Swagger/OpenAPI document metadata — same pattern as catalog-service/inventory-service.
 * Reachable at {@code /swagger-ui/index.html} and {@code /v3/api-docs}.
 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI cartServiceOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("ShopSphere Cart Service API")
                        .version("v1")
                        .description("""
                                Server-side shopping cart: Redis is the durable store, a local \
                                ConcurrentHashMap is a write-through cache in front of it. Concurrent \
                                add-to-cart requests for the SAME cart are correctly serialized via \
                                ConcurrentHashMap.compute — no external lock needed. See docs/adr/0011.""")
                        .contact(new Contact().name("ShopSphere").url("https://github.com/Sarathravi33/ShopSphere")));
    }
}
