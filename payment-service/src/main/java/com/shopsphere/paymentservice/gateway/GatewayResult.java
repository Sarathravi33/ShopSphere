package com.shopsphere.paymentservice.gateway;

/** Outcome of one simulated gateway charge attempt — a business decline is not a failure, it's a result. */
public record GatewayResult(boolean approved, String transactionId) {
}
