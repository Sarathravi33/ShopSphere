package com.shopsphere.orderservice.client.payment;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/**
 * Stands in for a real payment gateway — a payment-service is out of scope for Phase 5,
 * whose exercise is the Saga/outbox/Kafka mechanics, not a third integration's HTTP
 * contract. Declines deterministically at or above {@link #DECLINE_THRESHOLD} so the
 * saga's compensation path (see {@code OrderSagaOrchestrator}) is exercised by a real,
 * reproducible test rather than a randomly-flaking one.
 */
@Component
public class PaymentClient {

    public static final BigDecimal DECLINE_THRESHOLD = new BigDecimal("100000.00");

    public PaymentResult charge(Long orderId, BigDecimal amount) {
        if (amount.compareTo(DECLINE_THRESHOLD) >= 0) {
            return new PaymentResult(false, null);
        }
        return new PaymentResult(true, "stub-txn-" + orderId);
    }
}
