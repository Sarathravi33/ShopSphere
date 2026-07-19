package com.shopsphere.orderservice.client.pricing;

import java.math.BigDecimal;

/** Mirrors pricing-service's {@code LineItemRequest} wire shape. */
public record PricingLineItem(String productId, BigDecimal unitPrice, Integer quantity) {
}
