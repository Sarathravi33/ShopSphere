package com.shopsphere.pricingservice.pricing.discount;

import com.shopsphere.pricingservice.pricing.LineItem;

import java.math.BigDecimal;
import java.util.List;

/**
 * Exactly one implementation is selected and applied per quote — Strategy, not
 * Decorator, because these algorithms are mutually exclusive by business rule (a cart
 * has one active promotion, not several stacked at once). Contrast with
 * {@link com.shopsphere.pricingservice.pricing.addon.PriceComponent}, which stacks
 * 0..N add-ons — see docs/adr/0012-strategy-vs-decorator.md for why each concept got
 * the pattern it did, and what breaks if they were swapped.
 */
public interface DiscountStrategy {

    /**
     * @param lineItems the cart's line items
     * @return the discount amount to subtract from the subtotal — never negative,
     *         never more than the subtotal itself
     */
    BigDecimal calculateDiscount(List<LineItem> lineItems);

    static BigDecimal subtotal(List<LineItem> lineItems) {
        return lineItems.stream()
                .map(LineItem::lineTotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
