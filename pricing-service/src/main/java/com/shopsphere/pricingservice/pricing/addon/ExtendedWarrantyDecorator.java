package com.shopsphere.pricingservice.pricing.addon;

import java.math.BigDecimal;

public class ExtendedWarrantyDecorator extends AddOnDecorator {

    public ExtendedWarrantyDecorator(PriceComponent wrapped, BigDecimal fee) {
        super(wrapped, fee);
    }

    @Override
    public String getDescription() {
        return "Extended warranty";
    }
}
