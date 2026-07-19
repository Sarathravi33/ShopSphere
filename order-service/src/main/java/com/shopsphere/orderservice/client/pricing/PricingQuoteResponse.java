package com.shopsphere.orderservice.client.pricing;

import java.math.BigDecimal;
import java.util.List;

/** Mirrors pricing-service's {@code PricingResponse} wire shape. */
public record PricingQuoteResponse(
        BigDecimal subtotal,
        BigDecimal discount,
        BigDecimal afterDiscount,
        List<AddOnLine> addOns,
        BigDecimal total
) {
    public record AddOnLine(String description, BigDecimal fee) {
    }
}
