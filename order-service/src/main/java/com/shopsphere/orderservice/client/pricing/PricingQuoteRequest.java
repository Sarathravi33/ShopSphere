package com.shopsphere.orderservice.client.pricing;

import java.math.BigDecimal;
import java.util.List;

/** Mirrors pricing-service's {@code PricingRequest} wire shape. */
public record PricingQuoteRequest(
        List<PricingLineItem> lineItems,
        DiscountType discountType,
        BigDecimal discountValue,
        List<AddOn> addOns
) {
}
