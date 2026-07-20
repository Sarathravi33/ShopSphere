package com.shopsphere.shippingservice.kafka;

import java.time.Instant;

/** Mirrors order-service's {@code ShipmentRequestedEvent} wire shape — consumed from {@code shipment-requests}. */
public record ShipmentRequestedEvent(Long orderId, String customerId, Instant requestedAt) {
}
