package com.shopsphere.paymentservice.payment.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

@Schema(description = "A refund request for a previously-approved charge")
public record RefundRequest(
        @NotNull @Schema(example = "42") Long orderId
) {
}
