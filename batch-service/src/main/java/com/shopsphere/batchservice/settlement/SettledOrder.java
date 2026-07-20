package com.shopsphere.batchservice.settlement;

import java.math.BigDecimal;

/** The tax-calc'd output of one order, ready to write to the settlement table. */
public record SettledOrder(Long orderId, String customerId, BigDecimal itemsSubtotal, BigDecimal taxAmount, BigDecimal totalSettled, String settlementRun) {
}
