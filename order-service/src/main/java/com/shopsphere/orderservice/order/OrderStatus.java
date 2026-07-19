package com.shopsphere.orderservice.order;

/**
 * The Saga's explicit states, doubling as the {@link Order} entity's own status field
 * — the order *is* the saga's persisted state, not a separate state-machine object.
 * See {@code OrderSagaOrchestrator} and docs/adr/0014-saga-orchestration-vs-choreography.md.
 */
public enum OrderStatus {
    PENDING,
    INVENTORY_RESERVED,
    PAYMENT_CHARGED,
    SHIPMENT_CREATED,
    COMPLETED,
    COMPENSATING,
    CANCELLED
}
