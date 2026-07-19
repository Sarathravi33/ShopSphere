package com.shopsphere.pricingservice.pricing.addon;

/**
 * Decorator, not Strategy: zero-or-more add-ons stack around a base price, each one
 * independent of and unaware of the others. Any subset, in any combination, composes
 * correctly — see docs/adr/0012-strategy-vs-decorator.md for why this concept uses
 * Decorator while {@link com.shopsphere.pricingservice.pricing.discount.DiscountStrategy}
 * (which picks exactly one algorithm, never a combination) uses Strategy instead.
 */
public interface PriceComponent {

    /** The price including this component's own contribution and everything it wraps. */
    java.math.BigDecimal getPrice();

    /** Human-readable label for this layer alone (used to build an itemized breakdown). */
    String getDescription();
}
