package com.shopsphere.catalogservice.product.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

/**
 * Request body for {@code POST /api/products}. A separate type from {@link Product}
 * on purpose — the entity carries JPA/persistence concerns (id, createdAt) that a
 * caller creating a product should never be able to set directly.
 *
 * @param sku           unique product code; rejected with 409 if it already exists
 * @param name          display name shown to customers
 * @param description   optional longer-form description
 * @param category      facet used by the search/filter endpoint
 * @param price         must be zero or positive; stored as {@code NUMERIC(12,2)}
 * @param stockQuantity must be zero or positive; product is created {@code active=true}
 */
@Schema(description = "Fields required to create a new catalog product")
public record ProductCreateRequest(

        @NotBlank
        @Schema(example = "SKU-1001", description = "Unique product code")
        String sku,

        @NotBlank
        @Schema(example = "Wireless Mouse")
        String name,

        @Schema(example = "Ergonomic wireless mouse with USB receiver")
        String description,

        @NotBlank
        @Schema(example = "electronics")
        String category,

        @NotNull
        @DecimalMin(value = "0", inclusive = true)
        @Schema(example = "19.99")
        BigDecimal price,

        @NotNull
        @Min(0)
        @Schema(example = "50")
        Integer stockQuantity
) {
}
