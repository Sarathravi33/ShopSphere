package com.shopsphere.orderservice.outbox;

import java.math.BigDecimal;
import java.time.Instant;

/** Payload for the {@code ORDER_COMPLETED} outbox/Kafka event — see {@code OrderService#completeOrder}. */
public record OrderCompletedEvent(
        Long orderId,
        String customerId,
        BigDecimal totalAmount,
        boolean expedited,
        Instant completedAt
) {
}
