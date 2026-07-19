package com.shopsphere.orderservice.client.payment;

public record PaymentResult(boolean approved, String transactionId) {
}
