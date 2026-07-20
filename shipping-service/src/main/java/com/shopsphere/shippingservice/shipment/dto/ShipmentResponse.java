package com.shopsphere.shippingservice.shipment.dto;

import com.shopsphere.shippingservice.shipment.Shipment;
import com.shopsphere.shippingservice.shipment.ShipmentStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

@Schema(description = "A shipment and its current status")
public record ShipmentResponse(
        Long id,
        Long orderId,
        String customerId,
        ShipmentStatus status,
        String carrier,
        String trackingNumber,
        Instant createdAt
) {
    public static ShipmentResponse from(Shipment shipment) {
        return new ShipmentResponse(
                shipment.getId(),
                shipment.getOrderId(),
                shipment.getCustomerId(),
                shipment.getStatus(),
                shipment.getCarrier(),
                shipment.getTrackingNumber(),
                shipment.getCreatedAt());
    }
}
