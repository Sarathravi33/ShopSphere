package com.shopsphere.orderservice.client.pricing;

/** pricing-service rejected the quote request as invalid (400) — never retryable as-is. */
public class PricingRejectedException extends RuntimeException {

    public PricingRejectedException(String responseBody) {
        super("Pricing quote rejected: " + responseBody);
    }
}
