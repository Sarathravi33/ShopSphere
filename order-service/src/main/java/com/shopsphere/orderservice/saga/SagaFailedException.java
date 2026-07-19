package com.shopsphere.orderservice.saga;

/**
 * The checkout Saga aborted and fully compensated — every prior step it had completed
 * was rolled back before this is thrown. By the time a caller sees this, the order is
 * {@code CANCELLED} and any reserved inventory has been released (or a compensation
 * failure was recorded for manual reconciliation — see
 * {@code OrderSagaOrchestrator#releaseInReverseOrder}).
 */
public class SagaFailedException extends RuntimeException {

    public SagaFailedException(String message) {
        super(message);
    }

    public SagaFailedException(String message, Throwable cause) {
        super(message, cause);
    }
}
