package com.shopsphere.batchservice.settlement;

import java.math.BigDecimal;
import java.time.Instant;

/** One row read from order-service's order_db — items_subtotal is already aggregated at the SQL level (no N+1 per-order lookup). */
public record OrderSettlementInput(Long orderId, String customerId, BigDecimal itemsSubtotal, boolean expedited, Instant createdAt) {
}
