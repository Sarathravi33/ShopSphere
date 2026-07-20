package com.shopsphere.paymentservice.payment.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Result of a charge attempt")
public record ChargeResponse(
        Long paymentId,
        boolean approved,
        @Schema(description = "Present only if approved") String transactionId
) {
}
