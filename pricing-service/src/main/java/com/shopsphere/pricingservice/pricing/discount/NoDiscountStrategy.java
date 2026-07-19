package com.shopsphere.pricingservice.pricing.discount;

import com.shopsphere.pricingservice.pricing.LineItem;

import java.math.BigDecimal;
import java.util.List;

/**
 * The null-object case for {@link DiscountType#NONE} — exists so callers never need a
 * null/optional check for "no discount selected," just like every other
 * {@link DiscountStrategy}.
 */
public class NoDiscountStrategy implements DiscountStrategy {

    @Override
    public BigDecimal calculateDiscount(List<LineItem> lineItems) {
        return BigDecimal.ZERO;
    }
}
