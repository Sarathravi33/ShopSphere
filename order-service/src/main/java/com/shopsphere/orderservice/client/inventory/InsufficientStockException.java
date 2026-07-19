package com.shopsphere.orderservice.client.inventory;

/** Not enough available stock for the requested quantity (inventory-service returned 409). */
public class InsufficientStockException extends RuntimeException {

    public InsufficientStockException(String sku) {
        super("Insufficient stock for sku " + sku);
    }
}
