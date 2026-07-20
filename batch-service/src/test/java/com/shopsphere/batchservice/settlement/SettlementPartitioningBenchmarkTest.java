package com.shopsphere.batchservice.settlement;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Real, measured wall-clock proof that order-id-range partitioning (docs/adr/0027)
 * actually speeds up the settlement step, not just a claim. 300 orders, each with a
 * real {@code simulated-processing-delay-ms} (5ms in test config, matching prod's
 * default) so the comparison reflects genuine per-item work at scale rather than an
 * instant no-op that both strategies would blow through equally fast.
 */
@SpringBootTest
class SettlementPartitioningBenchmarkTest {

    private static final Logger log = LoggerFactory.getLogger(SettlementPartitioningBenchmarkTest.class);
    private static final LocalDate TEST_DATE = LocalDate.of(2098, 6, 15);
    private static final int ORDER_COUNT = 300;

    @Autowired
    private JobLauncher jobLauncher;

    @Autowired
    private Job settlementJob;

    @Autowired
    private Job partitionedSettlementJob;

    @Autowired
    @Qualifier("orderSourceDataSource")
    private DataSource orderSourceDataSource;

    @Autowired
    @Qualifier("batchDataSource")
    private DataSource batchDataSource;

    private JdbcTemplate orderJdbc;
    private JdbcTemplate batchJdbc;
    private long minOrderId;
    private long maxOrderId;

    @Test
    void partitionedSettlementIsMeasurablyFasterThanSingleThreaded() throws Exception {
        orderJdbc = new JdbcTemplate(orderSourceDataSource);
        batchJdbc = new JdbcTemplate(batchDataSource);
        seedOrders();

        // Unique suffix per test execution — a fixed suffix would collide with
        // Spring Batch's own JobInstanceAlreadyCompleteException on any repeat run
        // against this same persistent database (a test-hygiene gap, not an app bug).
        String runSuffix = String.valueOf(System.nanoTime());
        JobParameters singleThreadedParams = SettlementJobParameters.forDate(TEST_DATE, "single-" + runSuffix);
        long singleStart = System.nanoTime();
        JobExecution singleExecution = jobLauncher.run(settlementJob, singleThreadedParams);
        long singleElapsedMillis = (System.nanoTime() - singleStart) / 1_000_000;
        assertThat(singleExecution.getStatus()).isEqualTo(BatchStatus.COMPLETED);

        JobParameters partitionedParams = SettlementJobParameters.forDate(TEST_DATE, "partitioned-" + runSuffix);
        long partitionedStart = System.nanoTime();
        JobExecution partitionedExecution = jobLauncher.run(partitionedSettlementJob, partitionedParams);
        long partitionedElapsedMillis = (System.nanoTime() - partitionedStart) / 1_000_000;
        assertThat(partitionedExecution.getStatus()).isEqualTo(BatchStatus.COMPLETED);

        log.info("BENCHMARK RESULT — orders={} singleThreaded={}ms partitioned(gridSize=4)={}ms",
                ORDER_COUNT, singleElapsedMillis, partitionedElapsedMillis);

        assertThat(batchJdbc.queryForObject("SELECT COUNT(*) FROM settlement WHERE settlement_run = ?", Integer.class,
                singleThreadedParams.getString("settlementRun"))).isEqualTo(ORDER_COUNT);
        assertThat(batchJdbc.queryForObject("SELECT COUNT(*) FROM settlement WHERE settlement_run = ?", Integer.class,
                partitionedParams.getString("settlementRun"))).isEqualTo(ORDER_COUNT);

        assertThat(partitionedElapsedMillis)
                .as("partitioned (gridSize=4) should be meaningfully faster than single-threaded for %d orders with a real per-item delay", ORDER_COUNT)
                .isLessThan(singleElapsedMillis / 2);
    }

    private void seedOrders() {
        Instant createdAt = TEST_DATE.atStartOfDay(ZoneOffset.UTC).toInstant().plusSeconds(3600);
        Long firstId = null;
        Long lastId = null;
        for (int i = 0; i < ORDER_COUNT; i++) {
            Long orderId = orderJdbc.queryForObject(
                    "INSERT INTO orders (customer_id, status, total_amount, expedited, created_at) VALUES (?, 'COMPLETED', 100.00, false, ?) RETURNING id",
                    Long.class, "PARTITION-BENCH-" + i, Timestamp.from(createdAt));
            orderJdbc.update(
                    "INSERT INTO order_items (order_id, product_id, quantity, unit_price) VALUES (?, 'SKU-PARTITION-BENCH', 1, 100.00)",
                    orderId);
            if (firstId == null) {
                firstId = orderId;
            }
            lastId = orderId;
        }
        minOrderId = firstId;
        maxOrderId = lastId;
    }

    @AfterEach
    void cleanUp() {
        if (batchJdbc != null) {
            batchJdbc.update("DELETE FROM settlement WHERE settlement_run LIKE ?", TEST_DATE + "%");
        }
        if (orderJdbc != null && maxOrderId > 0) {
            orderJdbc.update("DELETE FROM order_items WHERE order_id BETWEEN ? AND ?", minOrderId, maxOrderId);
            orderJdbc.update("DELETE FROM orders WHERE id BETWEEN ? AND ?", minOrderId, maxOrderId);
        }
    }
}
