package com.shopsphere.pricingservice.config;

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
    public OpenAPI pricingServiceOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("ShopSphere Pricing Service API")
                        .version("v1")
                        .description("""
                                Quotes a cart: exactly one discount Strategy applied to the subtotal \
                                (percentage / flat amount / BOGO / none — mutually exclusive, chosen per \
                                request), then zero-or-more add-ons stacked via a Decorator chain \
                                (gift wrap / extended warranty / insurance — independently combinable). \
                                See docs/adr/0012-strategy-vs-decorator.md for why each concept uses the \
                                pattern it does, and what breaks if you swap them.""")
                        .contact(new Contact().name("ShopSphere").url("https://github.com/Sarathravi33/ShopSphere")));
    }
}
