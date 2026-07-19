package com.shopsphere.pricingservice.pricing.discount;

import com.shopsphere.pricingservice.pricing.LineItem;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** One nested class per {@link DiscountStrategy} implementation — related, but distinct algorithms. */
class DiscountStrategyTest {

    private static final List<LineItem> TWO_ITEMS = List.of(
            new LineItem("SKU-1", new BigDecimal("10.00"), 2),  // 20.00
            new LineItem("SKU-2", new BigDecimal("5.00"), 4)    // 20.00
    ); // subtotal = 40.00

    @Nested
    class Percentage {

        @Test
        void takesThePercentageOffTheWholeSubtotal() {
            DiscountStrategy strategy = new PercentageDiscountStrategy(new BigDecimal("10"));
            assertThat(strategy.calculateDiscount(TWO_ITEMS)).isEqualByComparingTo("4.00");
        }

        @Test
        void rejectsOutOfRangePercentage() {
            assertThatThrownBy(() -> new PercentageDiscountStrategy(new BigDecimal("150")))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Nested
    class FlatAmount {

        @Test
        void takesTheFlatAmountOff() {
            DiscountStrategy strategy = new FlatAmountDiscountStrategy(new BigDecimal("5.00"));
            assertThat(strategy.calculateDiscount(TWO_ITEMS)).isEqualByComparingTo("5.00");
        }

        @Test
        void neverDiscountsMoreThanTheSubtotal() {
            DiscountStrategy strategy = new FlatAmountDiscountStrategy(new BigDecimal("999.00"));
            assertThat(strategy.calculateDiscount(TWO_ITEMS)).isEqualByComparingTo("40.00");
        }
    }

    @Nested
    class Bogo {

        @Test
        void oneFreeUnitForEveryPairOfTheSameItem() {
            // SKU-1: qty 2 -> 1 free @ 10.00 = 10.00; SKU-2: qty 4 -> 2 free @ 5.00 = 10.00
            DiscountStrategy strategy = new BogoDiscountStrategy();
            assertThat(strategy.calculateDiscount(TWO_ITEMS)).isEqualByComparingTo("20.00");
        }

        @Test
        void oddQuantityLeavesOneUnitUnpaired() {
            List<LineItem> threeUnits = List.of(new LineItem("SKU-1", new BigDecimal("10.00"), 3));
            // 3 / 2 = 1 pair -> 1 free, the third unit doesn't pair with anything
            assertThat(new BogoDiscountStrategy().calculateDiscount(threeUnits)).isEqualByComparingTo("10.00");
        }

        @Test
        void singleUnitNeverQualifies() {
            List<LineItem> oneUnit = List.of(new LineItem("SKU-1", new BigDecimal("10.00"), 1));
            assertThat(new BogoDiscountStrategy().calculateDiscount(oneUnit)).isEqualByComparingTo("0.00");
        }
    }

    @Nested
    class None {

        @Test
        void alwaysZero() {
            assertThat(new NoDiscountStrategy().calculateDiscount(TWO_ITEMS)).isEqualByComparingTo("0.00");
        }
    }
}
