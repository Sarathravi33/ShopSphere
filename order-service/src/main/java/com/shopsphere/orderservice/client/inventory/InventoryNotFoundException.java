package com.shopsphere.orderservice.client.inventory;

/** No inventory record exists for the given SKU (inventory-service returned 404). */
public class InventoryNotFoundException extends RuntimeException {

    public InventoryNotFoundException(String sku) {
        super("No inventory record for sku " + sku);
    }
}
