package com.shopsphere.inventoryservice.inventory;

/**
 * Outcome of a decrement attempt. A sealed type rather than a boolean/exception so
 * callers are forced (via an exhaustive {@code switch}) to handle both outcomes
 * explicitly — "insufficient stock" is an expected business outcome here, not an
 * error condition worth throwing for.
 */
public sealed interface DecrementResult {

    record Success(int remainingQuantity) implements DecrementResult {
    }

    record InsufficientStock(int availableQuantity, int requestedQuantity) implements DecrementResult {
    }
}
