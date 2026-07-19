package com.shopsphere.pricingservice.pricing.addon;

import java.math.BigDecimal;

/** The innermost layer of the decorator chain — the price after discount, before any add-ons. */
public class BasePriceComponent implements PriceComponent {

    private final BigDecimal price;

    public BasePriceComponent(BigDecimal price) {
        this.price = price;
    }

    @Override
    public BigDecimal getPrice() {
        return price;
    }

    @Override
    public String getDescription() {
        return "Subtotal after discount";
    }
}
