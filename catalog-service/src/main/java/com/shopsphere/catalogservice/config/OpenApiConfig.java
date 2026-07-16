package com.shopsphere.catalogservice.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Swagger/OpenAPI metadata for this service. springdoc-openapi builds the actual API
 * shape (paths, schemas, parameters) from the {@code @Tag}/{@code @Operation}/
 * {@code @Schema} annotations on the controllers and DTOs — this bean only supplies
 * the document-level info block (title, version, description) shown at the top of
 * Swagger UI. Reachable at {@code /swagger-ui/index.html} and the raw spec at
 * {@code /v3/api-docs} once the service is running.
 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI catalogServiceOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("ShopSphere Catalog Service API")
                        .version("v1")
                        .description("""
                                Product catalog: faceted search with keyset pagination, single-product \
                                lookup by SKU, and product creation. Also exposes a small demo-order \
                                endpoint used only to prove the Phase 1 N+1 reproduce-then-fix exercise \
                                (see the orderdemo package) — not a real order API.""")
                        .contact(new Contact().name("ShopSphere").url("https://github.com/Sarathravi33/ShopSphere")));
    }
}
