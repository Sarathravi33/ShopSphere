package com.shopsphere.batchservice.trigger;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;

import javax.sql.DataSource;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves the real Kafka wiring end to end — an {@link EndOfDayEvent} message
 * genuinely launches the settlement Job via {@link EndOfDayEventListener}, not just
 * that the listener method compiles. Uses the throwaway-topic convention already
 * established in earlier phases (docs/adr/0019) is unnecessary here since
 * {@code end-of-day-events-test} (test config) is already a dedicated, non-production
 * topic distinct from the real {@code end-of-day-events}.
 */
@SpringBootTest
class EndOfDayEventListenerTest {

    // A unique date per test execution — a fixed date would collide with Spring
    // Batch's own JobInstanceAlreadyCompleteException on any repeat run against this
    // same persistent database (the real end-of-day trigger's identifying parameter
    // IS the date, with no run-suffix, matching production usage exactly).
    private static final LocalDate TEST_DATE = LocalDate.of(2097, 1, 1).plusDays(Math.abs(System.nanoTime() % 3000));

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Value("${batch.settlement.end-of-day-events-topic}")
    private String topic;

    @Autowired
    @Qualifier("orderSourceDataSource")
    private DataSource orderSourceDataSource;

    @Autowired
    @Qualifier("batchDataSource")
    private DataSource batchDataSource;

    private JdbcTemplate orderJdbc;
    private JdbcTemplate batchJdbc;
    private Long seededOrderId;

    @Test
    void endOfDayEventLaunchesTheSettlementJobForThatDate() throws Exception {
        orderJdbc = new JdbcTemplate(orderSourceDataSource);
        batchJdbc = new JdbcTemplate(batchDataSource);

        Instant createdAt = TEST_DATE.atStartOfDay(ZoneOffset.UTC).toInstant().plusSeconds(3600);
        seededOrderId = orderJdbc.queryForObject(
                "INSERT INTO orders (customer_id, status, total_amount, expedited, created_at) VALUES (?, 'COMPLETED', 100.00, false, ?) RETURNING id",
                Long.class, "END-OF-DAY-EVENT-TEST", Timestamp.from(createdAt));
        orderJdbc.update(
                "INSERT INTO order_items (order_id, product_id, quantity, unit_price) VALUES (?, 'SKU-EOD-TEST', 1, 100.00)",
                seededOrderId);

        EndOfDayEvent event = new EndOfDayEvent(TEST_DATE);
        kafkaTemplate.send(topic, objectMapper.writeValueAsString(event)).get(10, TimeUnit.SECONDS);

        boolean settled = waitUntil(() -> settlementRowCount() == 1, 15, TimeUnit.SECONDS);
        assertThat(settled).as("end-of-day event should have launched the settlement job for " + TEST_DATE).isTrue();
    }

    private long settlementRowCount() {
        Long count = batchJdbc.queryForObject(
                "SELECT COUNT(*) FROM settlement WHERE settlement_run = ?", Long.class, TEST_DATE.toString());
        return count == null ? 0 : count;
    }

    private static boolean waitUntil(java.util.function.BooleanSupplier condition, long timeout, TimeUnit unit) throws InterruptedException {
        long deadline = System.currentTimeMillis() + unit.toMillis(timeout);
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return true;
            }
            Thread.sleep(200);
        }
        return condition.getAsBoolean();
    }

    @AfterEach
    void cleanUp() {
        if (batchJdbc != null) {
            batchJdbc.update("DELETE FROM settlement WHERE settlement_run = ?", TEST_DATE.toString());
        }
        if (orderJdbc != null && seededOrderId != null) {
            orderJdbc.update("DELETE FROM order_items WHERE order_id = ?", seededOrderId);
            orderJdbc.update("DELETE FROM orders WHERE id = ?", seededOrderId);
        }
    }
}
