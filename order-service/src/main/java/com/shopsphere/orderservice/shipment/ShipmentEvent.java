package com.shopsphere.orderservice.shipment;

/** Mirrors shipping-service's {@code ShipmentEvent} wire shape — consumed from {@code shipment-events}. */
public record ShipmentEvent(
        Long orderId,
        String customerId,
        String status,
        Long shipmentId,
        String trackingNumber,
        String reason
) {
}
