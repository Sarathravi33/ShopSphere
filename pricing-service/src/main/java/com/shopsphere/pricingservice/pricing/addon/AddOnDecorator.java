package com.shopsphere.pricingservice.pricing.addon;

import java.math.BigDecimal;

/** Shared plumbing for every add-on decorator: hold the wrapped component, add a fixed fee on top. */
abstract class AddOnDecorator implements PriceComponent {

    private final PriceComponent wrapped;
    private final BigDecimal fee;

    protected AddOnDecorator(PriceComponent wrapped, BigDecimal fee) {
        this.wrapped = wrapped;
        this.fee = fee;
    }

    @Override
    public BigDecimal getPrice() {
        return wrapped.getPrice().add(fee);
    }
}
