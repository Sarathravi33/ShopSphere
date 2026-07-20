package com.shopsphere.batchservice.settlement;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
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
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves the exact claim docs/adr/0026 makes about chunk-level transaction
 * boundaries and restart: a poison row in chunk 2 of 3 fails the step, chunk 1's
 * rows are genuinely committed (not rolled back with the rest of the job), and
 * re-launching the SAME JobInstance after fixing the poison row resumes from where
 * it left off — chunk 1 is never re-read or re-written, only chunks 2-3 are
 * (newly) processed.
 */
@SpringBootTest
class SettlementJobRestartTest {

    private static final LocalDate TEST_DATE = LocalDate.of(2099, 1, 1);
    private static final String RUN_ID = "restart-test-" + System.nanoTime();

    @Autowired
    private JobLauncher jobLauncher;

    @Autowired
    private Job settlementJob;

    @Autowired
    @Qualifier("orderSourceDataSource")
    private DataSource orderSourceDataSource;

    @Autowired
    @Qualifier("batchDataSource")
    private DataSource batchDataSource;

    private JdbcTemplate orderJdbc;
    private JdbcTemplate batchJdbc;
    private List<Long> seededOrderIds;
    private String actualSettlementRun;

    @Test
    void chunk2FailureCommitsChunk1AndRestartResumesWithoutReprocessingIt() throws Exception {
        orderJdbc = new JdbcTemplate(orderSourceDataSource);
        batchJdbc = new JdbcTemplate(batchDataSource);
        seededOrderIds = seedNineOrdersWithPoisonRowInChunk2();

        JobParameters params = SettlementJobParameters.forDate(TEST_DATE, RUN_ID);
        actualSettlementRun = params.getString("settlementRun");

        JobExecution firstRun = jobLauncher.run(settlementJob, params);
        assertThat(firstRun.getStatus()).as("first run should fail on the poison row").isEqualTo(BatchStatus.FAILED);

        Integer afterFirstRun = batchJdbc.queryForObject(
                "SELECT COUNT(*) FROM settlement WHERE settlement_run = ?", Integer.class, settlementRunFor(params));
        assertThat(afterFirstRun).as("chunk 1 (orders 1-3) should be committed even though the job failed").isEqualTo(3);

        // "Ops fixes the bad data" — remove the poison condition.
        orderJdbc.update("UPDATE orders SET customer_id = 'SETTLEMENT-TEST-FIXED' WHERE id = ?", seededOrderIds.get(4));

        JobExecution secondRun = jobLauncher.run(settlementJob, params);
        assertThat(secondRun.getStatus()).as("restart with the fix in place should complete").isEqualTo(BatchStatus.COMPLETED);

        Integer afterRestart = batchJdbc.queryForObject(
                "SELECT COUNT(*) FROM settlement WHERE settlement_run = ?", Integer.class, settlementRunFor(params));
        assertThat(afterRestart).as("all 9 orders settled exactly once — no duplicates from re-reading chunk 1").isEqualTo(9);
    }

    private static String settlementRunFor(JobParameters params) {
        return params.getString("settlementRun");
    }

    private List<Long> seedNineOrdersWithPoisonRowInChunk2() {
        java.time.Instant createdAt = TEST_DATE.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().plusSeconds(3600);
        List<Long> ids = new java.util.ArrayList<>();
        for (int i = 1; i <= 9; i++) {
            String customerId = (i == 5) ? SettlementTaxProcessor.FORCE_FAILURE_CUSTOMER_ID : "SETTLEMENT-TEST-" + i;
            Long orderId = orderJdbc.queryForObject(
                    "INSERT INTO orders (customer_id, status, total_amount, expedited, created_at) VALUES (?, 'COMPLETED', 100.00, false, ?) RETURNING id",
                    Long.class, customerId, java.sql.Timestamp.from(createdAt));
            orderJdbc.update(
                    "INSERT INTO order_items (order_id, product_id, quantity, unit_price) VALUES (?, 'SKU-SETTLEMENT-TEST', 1, 100.00)",
                    orderId);
            ids.add(orderId);
        }
        return ids;
    }

    @AfterEach
    void cleanUp() {
        if (seededOrderIds != null) {
            for (Long orderId : seededOrderIds) {
                orderJdbc.update("DELETE FROM order_items WHERE order_id = ?", orderId);
                orderJdbc.update("DELETE FROM orders WHERE id = ?", orderId);
            }
        }
        if (actualSettlementRun != null) {
            batchJdbc.update("DELETE FROM settlement WHERE settlement_run = ?", actualSettlementRun);
        }
    }
}
