package com.shopsphere.orderservice.client.payment;

/** No approved payment exists for this order to refund (404) — shouldn't happen for an order that just charged successfully. */
public class PaymentNotFoundForRefundException extends RuntimeException {

    public PaymentNotFoundForRefundException(Long orderId) {
        super("No approved payment to refund for order " + orderId);
    }
}
