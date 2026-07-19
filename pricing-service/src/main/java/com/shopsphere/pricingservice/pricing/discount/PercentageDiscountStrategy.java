package com.shopsphere.pricingservice.pricing.discount;

import com.shopsphere.pricingservice.pricing.LineItem;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/** {@code percentageOff} (e.g. {@code 10} for 10%) taken off the whole subtotal. */
public class PercentageDiscountStrategy implements DiscountStrategy {

    private final BigDecimal percentageOff;

    public PercentageDiscountStrategy(BigDecimal percentageOff) {
        if (percentageOff.compareTo(BigDecimal.ZERO) < 0 || percentageOff.compareTo(BigDecimal.valueOf(100)) > 0) {
            throw new IllegalArgumentException("percentageOff must be between 0 and 100, was " + percentageOff);
        }
        this.percentageOff = percentageOff;
    }

    @Override
    public BigDecimal calculateDiscount(List<LineItem> lineItems) {
        BigDecimal subtotal = DiscountStrategy.subtotal(lineItems);
        return subtotal.multiply(percentageOff)
                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
    }
}
