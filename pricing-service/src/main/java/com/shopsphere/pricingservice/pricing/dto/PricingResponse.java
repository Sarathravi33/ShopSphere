package com.shopsphere.pricingservice.pricing.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.List;

/** Itemized quote — every stage of the calculation is broken out, not just the final total. */
@Schema(description = "An itemized quote")
public record PricingResponse(
        @Schema(example = "39.98") BigDecimal subtotal,
        @Schema(example = "4.00") BigDecimal discount,
        @Schema(example = "35.98") BigDecimal afterDiscount,
        List<AddOnLine> addOns,
        @Schema(example = "44.96") BigDecimal total
) {
    @Schema(description = "One applied add-on and its fee")
    public record AddOnLine(String description, BigDecimal fee) {
    }
}
