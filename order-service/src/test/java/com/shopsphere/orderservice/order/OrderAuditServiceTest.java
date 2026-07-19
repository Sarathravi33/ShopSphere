package com.shopsphere.orderservice.order;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Proves the one claim {@link OrderAuditService}'s Javadoc makes: a {@code
 * REQUIRES_NEW} audit write survives even when the transaction that called it later
 * rolls back. {@link RollbackHelper#writeAuditThenRollback} is a plain
 * {@code @Transactional} (default {@code REQUIRED}) method — the same shape as any
 * real saga step — that writes an audit row and then forces its own transaction to
 * roll back; if {@code record} had joined that transaction instead of starting its
 * own, the audit row would vanish along with it.
 */
@SpringBootTest
class OrderAuditServiceTest {

    private static final Long TEST_ORDER_ID = -999L;

    @Autowired
    private OrderAuditLogRepository auditLogRepository;

    @Autowired
    private RollbackHelper rollbackHelper;

    @AfterEach
    void cleanUp() {
        auditLogRepository.findByOrderIdOrderByCreatedAtAsc(TEST_ORDER_ID)
                .forEach(log -> auditLogRepository.deleteById(log.getId()));
    }

    @Test
    void auditRowSurvivesRollbackOfTheSurroundingTransaction() {
        assertThrows(RuntimeException.class, () -> rollbackHelper.writeAuditThenRollback(TEST_ORDER_ID));

        List<OrderAuditLog> logs = auditLogRepository.findByOrderIdOrderByCreatedAtAsc(TEST_ORDER_ID);
        assertThat(logs).hasSize(1);
        assertThat(logs.get(0).getEventType()).isEqualTo("TEST_EVENT_SURVIVES_ROLLBACK");
    }

    @TestConfiguration
    static class RollbackHelperConfig {
        @Bean
        RollbackHelper rollbackHelper(OrderAuditService auditService) {
            return new RollbackHelper(auditService);
        }
    }

    /**
     * A stand-in for any real saga step: a normal {@code REQUIRED}-propagation
     * transactional method that calls {@link OrderAuditService#record} partway
     * through, then fails.
     */
    static class RollbackHelper {
        private final OrderAuditService auditService;

        RollbackHelper(OrderAuditService auditService) {
            this.auditService = auditService;
        }

        @Transactional
        public void writeAuditThenRollback(Long orderId) {
            auditService.record(orderId, "TEST_EVENT_SURVIVES_ROLLBACK", "proving REQUIRES_NEW isolation from the caller's transaction");
            throw new RuntimeException("force rollback of the surrounding transaction");
        }
    }
}
