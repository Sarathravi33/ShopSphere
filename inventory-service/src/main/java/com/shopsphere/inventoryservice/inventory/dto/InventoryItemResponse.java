package com.shopsphere.inventoryservice.inventory.dto;

import com.shopsphere.inventoryservice.inventory.InventoryItem;
import io.swagger.v3.oas.annotations.media.Schema;

/** Read-facing view of an {@link InventoryItem} — omits {@code version}/{@code createdAt}, internal concerns. */
@Schema(description = "Current stock level for a SKU")
public record InventoryItemResponse(
        @Schema(example = "SKU-DEMO-1") String sku,
        @Schema(example = "50") int availableQuantity
) {
    public static InventoryItemResponse from(InventoryItem item) {
        return new InventoryItemResponse(item.getSku(), item.getAvailableQuantity());
    }
}
