package com.shopsphere.orderservice.saga.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

@Schema(description = "One line item in a checkout request")
public record CheckoutLineItem(
        @NotBlank @Schema(example = "SKU-DEMO-1") String sku,
        @NotNull @DecimalMin(value = "0.01") @Schema(example = "19.99") BigDecimal unitPrice,
        @NotNull @Min(1) @Schema(example = "2") Integer quantity
) {
}
