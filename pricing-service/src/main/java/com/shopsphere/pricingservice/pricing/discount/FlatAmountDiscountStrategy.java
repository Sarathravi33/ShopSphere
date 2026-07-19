package com.shopsphere.pricingservice.pricing.discount;

import com.shopsphere.pricingservice.pricing.LineItem;

import java.math.BigDecimal;
import java.util.List;

/**
 * A fixed amount off the subtotal — capped at the subtotal itself, since a discount
 * can never make the total negative (a $50 coupon on a $20 cart discounts $20, not $50).
 */
public class FlatAmountDiscountStrategy implements DiscountStrategy {

    private final BigDecimal flatAmount;

    public FlatAmountDiscountStrategy(BigDecimal flatAmount) {
        if (flatAmount.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("flatAmount must not be negative, was " + flatAmount);
        }
        this.flatAmount = flatAmount;
    }

    @Override
    public BigDecimal calculateDiscount(List<LineItem> lineItems) {
        BigDecimal subtotal = DiscountStrategy.subtotal(lineItems);
        return flatAmount.min(subtotal);
    }
}
