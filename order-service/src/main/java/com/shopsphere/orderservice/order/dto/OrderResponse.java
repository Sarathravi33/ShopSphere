package com.shopsphere.orderservice.order.dto;

import com.shopsphere.orderservice.order.Order;
import com.shopsphere.orderservice.order.OrderItem;
import com.shopsphere.orderservice.order.OrderStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@Schema(description = "An order and its current Saga status")
public record OrderResponse(
        Long id,
        String customerId,
        OrderStatus status,
        BigDecimal totalAmount,
        boolean expedited,
        Instant createdAt,
        List<OrderItemResponse> items
) {
    public static OrderResponse from(Order order) {
        return new OrderResponse(
                order.getId(),
                order.getCustomerId(),
                order.getStatus(),
                order.getTotalAmount(),
                order.isExpedited(),
                order.getCreatedAt(),
                order.getItems().stream().map(OrderItemResponse::from).toList()
        );
    }

    @Schema(description = "One line item on the order")
    public record OrderItemResponse(String productId, int quantity, BigDecimal unitPrice) {
        public static OrderItemResponse from(OrderItem item) {
            return new OrderItemResponse(item.getProductId(), item.getQuantity(), item.getUnitPrice());
        }
    }
}
