package com.shopsphere.orderservice.client.payment;

/**
 * payment-service's fraud-check or gateway ThreadPoolBulkhead is saturated (429) —
 * transient, safe to retry, distinct from {@link PaymentGatewayCircuitOpenException}
 * (a longer-lived, don't-retry-immediately condition).
 */
public class PaymentServiceBusyException extends RuntimeException {

    public PaymentServiceBusyException() {
        super("payment-service is over capacity right now — retry shortly");
    }
}
