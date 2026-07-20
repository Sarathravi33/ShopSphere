package com.shopsphere.shippingservice.kafka;

/**
 * Published to {@code shipment-events} — either a {@code CREATED} outcome
 * ({@code shipmentId}/{@code trackingNumber} populated) or a {@code FAILED} outcome
 * ({@code reason} populated instead). order-service's {@code OrderShipmentEventListener}
 * completes the order on {@code CREATED} and compensates (release inventory, refund
 * payment) on {@code FAILED}.
 */
public record ShipmentEvent(
        Long orderId,
        String customerId,
        String status,
        Long shipmentId,
        String trackingNumber,
        String reason
) {
    public static ShipmentEvent created(Long orderId, String customerId, Long shipmentId, String trackingNumber) {
        return new ShipmentEvent(orderId, customerId, "CREATED", shipmentId, trackingNumber, null);
    }

    public static ShipmentEvent failed(Long orderId, String customerId, String reason) {
        return new ShipmentEvent(orderId, customerId, "FAILED", null, null, reason);
    }
}
