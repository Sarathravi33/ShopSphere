package com.shopsphere.bulkimportservice.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Swagger/OpenAPI metadata for this service — see catalog-service's OpenApiConfig for
 * why this bean only supplies the document-level info block. Reachable at
 * {@code /swagger-ui/index.html} and the raw spec at {@code /v3/api-docs} once the
 * service is running. See docs/adr/0024 (streaming vs in-memory ingestion) and
 * docs/adr/0025 (memory-mapped vs sequential export).
 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI bulkImportServiceOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("ShopSphere Bulk Import Service API")
                        .version("v1")
                        .description("""
                                Merchant bulk product CSV upload (bounded-memory streaming ingestion, \
                                not the deliberately-OOMing naive alternative proven in tests), a \
                                drop-folder watcher for hands-off ingestion, and an order-history export \
                                benchmark comparing memory-mapped vs sequential writes.""")
                        .contact(new Contact().name("ShopSphere").url("https://github.com/Sarathravi33/ShopSphere")));
    }
}
