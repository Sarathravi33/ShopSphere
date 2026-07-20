package com.shopsphere.shippingservice.kafka;

/**
 * Stands in for a real carrier-API outage — a real shipping-carrier integration is out
 * of scope for this exercise, whose point is the retry/DLT/failure-event mechanics
 * around the call. Triggered deterministically by
 * {@link ShipmentRequestedEvent#customerId()} containing
 * {@link ShipmentRequestListener#SIMULATE_FAILURE_MARKER}, the same sentinel-based
 * pattern already used by payment-service's stubs.
 */
public class SimulatedCarrierException extends RuntimeException {

    public SimulatedCarrierException(String message) {
        super(message);
    }
}
