package com.shopsphere.pricingservice.pricing.addon;

import java.math.BigDecimal;

/**
 * The catalog of available add-ons and their fixed fees. A request selects any subset
 * (including none, or all three) — see {@link com.shopsphere.pricingservice.pricing.PricingService}
 * for how a selection becomes a stacked {@link PriceComponent} chain.
 */
public enum AddOn {
    GIFT_WRAP(new BigDecimal("3.99")),
    EXTENDED_WARRANTY(new BigDecimal("9.99")),
    INSURANCE(new BigDecimal("4.99"));

    private final BigDecimal fee;

    AddOn(BigDecimal fee) {
        this.fee = fee;
    }

    public BigDecimal getFee() {
        return fee;
    }
}
