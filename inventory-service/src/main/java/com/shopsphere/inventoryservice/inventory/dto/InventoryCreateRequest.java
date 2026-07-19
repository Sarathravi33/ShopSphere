package com.shopsphere.inventoryservice.inventory.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** Request body for {@code POST /api/inventory} — seeds a new SKU's stock count. */
@Schema(description = "Fields required to register a new SKU's stock count")
public record InventoryCreateRequest(
        @NotBlank @Schema(example = "SKU-DEMO-1") String sku,
        @NotNull @Min(0) @Schema(example = "50") Integer initialQuantity
) {
}
