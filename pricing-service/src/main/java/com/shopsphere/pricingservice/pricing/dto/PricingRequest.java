package com.shopsphere.pricingservice.pricing.dto;

import com.shopsphere.pricingservice.pricing.addon.AddOn;
import com.shopsphere.pricingservice.pricing.discount.DiscountType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.List;

/**
 * @param discountValue meaning depends on {@code discountType}: the percentage
 *                       (0-100) for {@code PERCENTAGE}, the currency amount for
 *                       {@code FLAT_AMOUNT}; required for those two, ignored for
 *                       {@code NONE}/{@code BOGO}
 * @param addOns         zero or more, any combination — {@code null}/omitted means none
 */
@Schema(description = "A cart to quote: line items, exactly one discount rule, and any number of add-ons")
public record PricingRequest(
        @NotEmpty @Valid List<LineItemRequest> lineItems,
        @NotNull DiscountType discountType,
        @Schema(example = "10", description = "Percentage (0-100) for PERCENTAGE, currency amount for FLAT_AMOUNT; ignored otherwise") BigDecimal discountValue,
        @Schema(description = "Any combination of GIFT_WRAP, EXTENDED_WARRANTY, INSURANCE") List<AddOn> addOns
) {
}
