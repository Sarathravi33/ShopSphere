package com.shopsphere.batchservice.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Swagger/OpenAPI metadata for this service — see catalog-service's OpenApiConfig for
 * why this bean only supplies the document-level info block. Reachable at
 * {@code /swagger-ui/index.html} and the raw spec at {@code /v3/api-docs} once the
 * service is running. See docs/adr/0026 (batch architecture, cross-service datasources)
 * and docs/adr/0027 (partitioning + event-driven/cron triggers).
 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI batchServiceOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("ShopSphere Batch Service API")
                        .version("v1")
                        .description("""
                                Manual triggers for the nightly settlement Job (single-threaded and \
                                partitioned) and the bulk price-update Job — real production triggers \
                                are a Kafka end-of-day-events message and a cron fallback, both of which \
                                call the same JobLauncher these endpoints call directly.""")
                        .contact(new Contact().name("ShopSphere").url("https://github.com/Sarathravi33/ShopSphere")));
    }
}
