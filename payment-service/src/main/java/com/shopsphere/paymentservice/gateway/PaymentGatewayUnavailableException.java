package com.shopsphere.paymentservice.gateway;

/**
 * The simulated gateway itself failed (a transient outage) — distinct from a business
 * decline, which is a normal {@link GatewayResult}, not an exception. This is the
 * failure type the {@code paymentGateway} CircuitBreaker counts toward its failure
 * rate; see docs/adr/0018.
 */
public class PaymentGatewayUnavailableException extends RuntimeException {

    public PaymentGatewayUnavailableException(String message) {
        super(message);
    }
}
