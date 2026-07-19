package com.shopsphere.orderservice.saga.dto;

import com.shopsphere.orderservice.order.OrderStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

@Schema(description = "Result of a completed checkout Saga")
public record CheckoutResult(Long orderId, OrderStatus status, BigDecimal total) {
}
