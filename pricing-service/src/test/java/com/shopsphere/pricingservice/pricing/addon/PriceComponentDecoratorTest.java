package com.shopsphere.pricingservice.pricing.addon;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves the Decorator claim concretely: any subset of add-ons, in any order, stacks
 * onto the base price correctly — no add-on needs to know about any other.
 */
class PriceComponentDecoratorTest {

    private static final BigDecimal BASE_PRICE = new BigDecimal("35.98");

    @Test
    void singleDecoratorAddsItsFeeToTheBase() {
        PriceComponent component = new GiftWrapDecorator(new BasePriceComponent(BASE_PRICE), new BigDecimal("3.99"));
        assertThat(component.getPrice()).isEqualByComparingTo("39.97");
    }

    @Test
    void stackingAllThreeAddsAllThreeFees() {
        PriceComponent component = new BasePriceComponent(BASE_PRICE);
        component = new GiftWrapDecorator(component, new BigDecimal("3.99"));
        component = new ExtendedWarrantyDecorator(component, new BigDecimal("9.99"));
        component = new InsuranceDecorator(component, new BigDecimal("4.99"));

        // 35.98 + 3.99 + 9.99 + 4.99 = 54.95
        assertThat(component.getPrice()).isEqualByComparingTo("54.95");
    }

    @Test
    void stackingOrderDoesNotAffectTheTotal() {
        PriceComponent orderA = new InsuranceDecorator(
                new GiftWrapDecorator(new BasePriceComponent(BASE_PRICE), new BigDecimal("3.99")),
                new BigDecimal("4.99"));
        PriceComponent orderB = new GiftWrapDecorator(
                new InsuranceDecorator(new BasePriceComponent(BASE_PRICE), new BigDecimal("4.99")),
                new BigDecimal("3.99"));

        assertThat(orderA.getPrice()).isEqualByComparingTo(orderB.getPrice());
    }

    @Test
    void noAddOnsLeavesTheBasePriceUnchanged() {
        PriceComponent component = new BasePriceComponent(BASE_PRICE);
        assertThat(component.getPrice()).isEqualByComparingTo(BASE_PRICE);
    }
}
