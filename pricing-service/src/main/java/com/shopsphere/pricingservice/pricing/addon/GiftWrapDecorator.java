package com.shopsphere.pricingservice.pricing.addon;

import java.math.BigDecimal;

public class GiftWrapDecorator extends AddOnDecorator {

    public GiftWrapDecorator(PriceComponent wrapped, BigDecimal fee) {
        super(wrapped, fee);
    }

    @Override
    public String getDescription() {
        return "Gift wrap";
    }
}
