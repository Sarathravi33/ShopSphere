package com.shopsphere.inventoryservice.inventory.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** Request body for {@code POST /api/inventory/{sku}/release} — the Saga compensation for a prior decrement. */
@Schema(description = "How much previously-reserved stock to release back")
public record ReleaseRequest(
        @NotNull @Min(1) @Schema(example = "2") Integer quantity
) {
}
