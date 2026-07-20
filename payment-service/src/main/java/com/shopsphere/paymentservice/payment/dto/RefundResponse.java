package com.shopsphere.paymentservice.payment.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

@Schema(description = "Result of a refund")
public record RefundResponse(Long paymentId, BigDecimal amount, boolean refunded) {
}
