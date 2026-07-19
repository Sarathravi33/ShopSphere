package com.shopsphere.pricingservice.pricing.discount;

import com.shopsphere.pricingservice.pricing.LineItem;

import java.math.BigDecimal;
import java.util.List;

/**
 * "Buy one get one free," applied per line item independently: every second unit of
 * the same product is free. Unlike {@link PercentageDiscountStrategy}/
 * {@link FlatAmountDiscountStrategy}, this needs each line item's quantity
 * individually, not just the aggregate subtotal — a single quantity-1 item never
 * qualifies, quantity-2 gives one free, quantity-3 still only one free (the third
 * doesn't pair with anything), quantity-4 gives two free, and so on.
 */
public class BogoDiscountStrategy implements DiscountStrategy {

    @Override
    public BigDecimal calculateDiscount(List<LineItem> lineItems) {
        return lineItems.stream()
                .map(item -> item.unitPrice().multiply(BigDecimal.valueOf(item.quantity() / 2)))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
