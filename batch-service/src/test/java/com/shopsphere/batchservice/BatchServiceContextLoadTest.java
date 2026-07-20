package com.shopsphere.batchservice;

import org.junit.jupiter.api.Test;
import org.springframework.batch.core.Job;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;

/** Smoke test: three real datasources, Flyway (batch_db), and Spring Batch's own schema init all wire up correctly, and all three Jobs are discoverable beans. */
@SpringBootTest
class BatchServiceContextLoadTest {

    @Autowired
    private DataSource batchDataSource;

    @Autowired
    @Qualifier("orderSourceDataSource")
    private DataSource orderSourceDataSource;

    @Autowired
    @Qualifier("bulkImportSourceDataSource")
    private DataSource bulkImportSourceDataSource;

    @Autowired
    private Job settlementJob;

    @Autowired
    private Job partitionedSettlementJob;

    @Autowired
    private Job bulkPriceUpdateJob;

    @Test
    void contextLoadsWithAllThreeDataSourcesAndJobs() {
        assertThat(batchDataSource).isNotNull();
        assertThat(orderSourceDataSource).isNotNull();
        assertThat(bulkImportSourceDataSource).isNotNull();
        assertThat(settlementJob.getName()).isEqualTo("settlementJob");
        assertThat(partitionedSettlementJob.getName()).isEqualTo("partitionedSettlementJob");
        assertThat(bulkPriceUpdateJob.getName()).isEqualTo("bulkPriceUpdateJob");
    }
}
