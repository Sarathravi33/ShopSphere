package com.shopsphere.orderservice.client.inventory;

/**
 * inventory-service's per-SKU admission gate timed out (429) — high contention on this
 * SKU right now. Distinct from {@link InsufficientStockException}: this is a transient
 * condition safe to retry, not a hard "abort the saga" signal.
 */
public class InventoryBusyException extends RuntimeException {

    public InventoryBusyException(String sku) {
        super("Inventory admission gate busy for sku " + sku + " — retry shortly");
    }
}
