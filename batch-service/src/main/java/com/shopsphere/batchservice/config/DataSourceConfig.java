package com.shopsphere.batchservice.config;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;

/**
 * Three datasources, one primary: {@code batchDataSource} (batch_db) is what Spring
 * Boot auto-configures Flyway and Spring Batch's own {@code JobRepository} against —
 * batch-service's own domain tables (settlement, product_price_snapshot) and Spring
 * Batch's metadata tables both live here. {@code orderSourceDataSource} and
 * {@code bulkImportSourceDataSource} are read-only connections into order-service's
 * and bulk-import-service's own databases, wired directly into this service's
 * {@code JdbcCursorItemReader} beans — never into a JPA repository, and never
 * written to. See docs/adr/0026 for why this is a deliberate, documented exception to
 * this project's usual one-database-per-service isolation.
 */
@Configuration
public class DataSourceConfig {

    @Primary
    @Bean
    @ConfigurationProperties("spring.datasource")
    public DataSourceProperties batchDataSourceProperties() {
        return new DataSourceProperties();
    }

    @Primary
    @Bean
    public DataSource batchDataSource() {
        return batchDataSourceProperties().initializeDataSourceBuilder().build();
    }

    @Bean
    @ConfigurationProperties("batch.order-source.datasource")
    public DataSourceProperties orderSourceDataSourceProperties() {
        return new DataSourceProperties();
    }

    @Bean
    public DataSource orderSourceDataSource() {
        return orderSourceDataSourceProperties().initializeDataSourceBuilder().build();
    }

    @Bean
    @ConfigurationProperties("batch.bulk-import-source.datasource")
    public DataSourceProperties bulkImportSourceDataSourceProperties() {
        return new DataSourceProperties();
    }

    @Bean
    public DataSource bulkImportSourceDataSource() {
        return bulkImportSourceDataSourceProperties().initializeDataSourceBuilder().build();
    }

    @Bean
    public JdbcTemplate batchJdbcTemplate(@Qualifier("batchDataSource") DataSource batchDataSource) {
        return new JdbcTemplate(batchDataSource);
    }
}
