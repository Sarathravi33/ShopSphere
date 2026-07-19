package com.shopsphere.pricingservice.pricing;

import com.shopsphere.pricingservice.pricing.addon.AddOn;
import com.shopsphere.pricingservice.pricing.discount.DiscountType;
import com.shopsphere.pricingservice.pricing.dto.LineItemRequest;
import com.shopsphere.pricingservice.pricing.dto.PricingRequest;
import com.shopsphere.pricingservice.pricing.dto.PricingResponse;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Integration of both patterns through the actual service used by the controller — no Spring context needed, plain instantiation. */
class PricingServiceTest {

    private final PricingService pricingService = new PricingService();

    private static final List<LineItemRequest> ONE_ITEM = List.of(new LineItemRequest("SKU-1", new BigDecimal("20.00"), 2)); // subtotal 40.00

    @Test
    void noDiscountNoAddOns() {
        PricingResponse response = pricingService.quote(new PricingRequest(ONE_ITEM, DiscountType.NONE, null, null));

        assertThat(response.subtotal()).isEqualByComparingTo("40.00");
        assertThat(response.discount()).isEqualByComparingTo("0.00");
        assertThat(response.total()).isEqualByComparingTo("40.00");
        assertThat(response.addOns()).isEmpty();
    }

    @Test
    void percentageDiscountPlusTwoStackedAddOns() {
        PricingResponse response = pricingService.quote(new PricingRequest(
                ONE_ITEM, DiscountType.PERCENTAGE, new BigDecimal("10"),
                List.of(AddOn.GIFT_WRAP, AddOn.INSURANCE)));

        assertThat(response.subtotal()).isEqualByComparingTo("40.00");
        assertThat(response.discount()).isEqualByComparingTo("4.00");
        assertThat(response.afterDiscount()).isEqualByComparingTo("36.00");
        assertThat(response.addOns()).hasSize(2);
        // 36.00 + 3.99 (gift wrap) + 4.99 (insurance) = 44.98
        assertThat(response.total()).isEqualByComparingTo("44.98");
    }

    @Test
    void bogoDiscountAppliesWithoutAValue() {
        PricingResponse response = pricingService.quote(new PricingRequest(ONE_ITEM, DiscountType.BOGO, null, null));

        // qty 2 -> 1 free @ 20.00 = 20.00
        assertThat(response.discount()).isEqualByComparingTo("20.00");
        assertThat(response.total()).isEqualByComparingTo("20.00");
    }

    @Test
    void percentageDiscountWithoutAValueIsRejected() {
        assertThatThrownBy(() -> pricingService.quote(new PricingRequest(ONE_ITEM, DiscountType.PERCENTAGE, null, null)))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("discountValue");
    }

    @Test
    void flatAmountDiscountWithoutAValueIsRejected() {
        assertThatThrownBy(() -> pricingService.quote(new PricingRequest(ONE_ITEM, DiscountType.FLAT_AMOUNT, null, null)))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("discountValue");
    }

    @Test
    void allThreeAddOnsStackWithNoDiscount() {
        PricingResponse response = pricingService.quote(new PricingRequest(
                ONE_ITEM, DiscountType.NONE, null,
                List.of(AddOn.GIFT_WRAP, AddOn.EXTENDED_WARRANTY, AddOn.INSURANCE)));

        // 40.00 + 3.99 + 9.99 + 4.99 = 58.97
        assertThat(response.total()).isEqualByComparingTo("58.97");
        assertThat(response.addOns()).hasSize(3);
    }
}
