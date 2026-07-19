package com.shopsphere.orderservice.saga.dto;

import com.shopsphere.orderservice.client.pricing.AddOn;
import com.shopsphere.orderservice.client.pricing.DiscountType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.List;

@Schema(description = "A checkout request — drives the full order Saga: pricing, inventory reservation, payment, shipment")
public record CheckoutRequest(
        @NotBlank @Schema(example = "customer-42") String customerId,
        @NotEmpty @Valid List<CheckoutLineItem> items,
        @NotNull DiscountType discountType,
        @Schema(example = "10", description = "Percentage (0-100) for PERCENTAGE, currency amount for FLAT_AMOUNT; ignored otherwise") BigDecimal discountValue,
        @Schema(description = "Any combination of GIFT_WRAP, EXTENDED_WARRANTY, INSURANCE") List<AddOn> addOns,
        @Schema(description = "Jumps this order ahead of standard ones in the fulfillment dispatch queue") boolean expedited
) {
}
