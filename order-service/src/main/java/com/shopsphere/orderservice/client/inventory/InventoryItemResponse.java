package com.shopsphere.orderservice.client.inventory;

/** Mirrors inventory-service's {@code InventoryItemResponse} wire shape. */
public record InventoryItemResponse(String sku, int availableQuantity) {
}
