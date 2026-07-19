package com.shopsphere.inventoryservice.inventory.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** Request body for {@code POST /api/inventory/{sku}/decrement}. */
@Schema(description = "How much stock to decrement")
public record DecrementRequest(
        @NotNull @Min(1) @Schema(example = "2") Integer quantity
) {
}
