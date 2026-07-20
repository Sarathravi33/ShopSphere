package com.shopsphere.orderservice.client.payment;

/** A single gateway call failed (502) — payment-service's own gateway simulation had a transient outage. */
public class PaymentGatewayFailedException extends RuntimeException {

    public PaymentGatewayFailedException(String responseBody) {
        super("Payment gateway call failed: " + responseBody);
    }
}
