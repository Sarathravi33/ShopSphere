package com.shopsphere.pricingservice.pricing.discount;

/** Which {@link DiscountStrategy} a quote request selects — exactly one, never a combination. */
public enum DiscountType {
    NONE,
    PERCENTAGE,
    FLAT_AMOUNT,
    BOGO
}
