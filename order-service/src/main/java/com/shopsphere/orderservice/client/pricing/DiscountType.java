package com.shopsphere.orderservice.client.pricing;

/** Mirrors pricing-service's {@code DiscountType} — must match its enum names exactly, they travel over JSON by name. */
public enum DiscountType {
    NONE,
    PERCENTAGE,
    FLAT_AMOUNT,
    BOGO
}
