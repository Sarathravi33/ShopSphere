package com.shopsphere.pricingservice.pricing.addon;

import java.math.BigDecimal;

public class InsuranceDecorator extends AddOnDecorator {

    public InsuranceDecorator(PriceComponent wrapped, BigDecimal fee) {
        super(wrapped, fee);
    }

    @Override
    public String getDescription() {
        return "Insurance";
    }
}
