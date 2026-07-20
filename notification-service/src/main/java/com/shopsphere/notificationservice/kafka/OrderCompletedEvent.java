package com.shopsphere.notificationservice.kafka;

import java.math.BigDecimal;
import java.time.Instant;

/** Mirrors order-service's {@code OrderCompletedEvent} wire shape — consumed from {@code order-events}. */
public record OrderCompletedEvent(
        Long orderId,
        String customerId,
        BigDecimal totalAmount,
        boolean expedited,
        Instant completedAt
) {
}
