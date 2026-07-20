package com.shopsphere.paymentservice.payment.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

@Schema(description = "A charge request for one order")
public record ChargeRequest(
        @NotNull @Schema(example = "42") Long orderId,
        @NotNull @DecimalMin(value = "0.01") @Schema(example = "69.95") BigDecimal amount
) {
}
