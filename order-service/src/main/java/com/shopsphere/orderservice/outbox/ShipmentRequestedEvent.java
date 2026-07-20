package com.shopsphere.orderservice.outbox;

import java.time.Instant;

/** Payload for the {@code SHIPMENT_REQUESTED} outbox/Kafka event — see {@code OrderService#requestShipment}. */
public record ShipmentRequestedEvent(Long orderId, String customerId, Instant requestedAt) {
}
