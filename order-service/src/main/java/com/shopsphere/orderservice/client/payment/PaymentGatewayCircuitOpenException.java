package com.shopsphere.orderservice.client.payment;

/**
 * payment-service's {@code paymentGateway} CircuitBreaker is open (503) — the gateway
 * has been failing too often; don't retry immediately, unlike a plain busy signal
 * ({@link PaymentServiceBusyException}).
 */
public class PaymentGatewayCircuitOpenException extends RuntimeException {

    public PaymentGatewayCircuitOpenException() {
        super("payment-service's gateway circuit is open — don't retry immediately");
    }
}
