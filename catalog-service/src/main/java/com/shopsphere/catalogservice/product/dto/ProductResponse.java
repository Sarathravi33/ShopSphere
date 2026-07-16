package com.shopsphere.catalogservice.product.dto;

import com.shopsphere.catalogservice.product.Product;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

/**
 * Read-facing view of a {@link Product}. Kept separate from the entity so the JSON
 * shape returned to clients doesn't change every time the entity's persistence
 * mapping does, and so entity fields we don't want to expose (e.g. {@code active},
 * {@code createdAt}) simply aren't listed here.
 */
@Schema(description = "A single product as returned by search/lookup/create endpoints")
public record ProductResponse(
        @Schema(example = "91") Long id,
        @Schema(example = "SKU-DEMO-1") String sku,
        @Schema(example = "Wireless Mouse") String name,
        @Schema(example = "Ergonomic wireless mouse") String description,
        @Schema(example = "electronics") String category,
        @Schema(example = "19.99") BigDecimal price,
        @Schema(example = "50") int stockQuantity,
        @Schema(example = "true", description = "Derived: stockQuantity > 0") boolean inStock
) {
    /** Maps the persistence entity to its public response shape. */
    public static ProductResponse from(Product product) {
        return new ProductResponse(
                product.getId(),
                product.getSku(),
                product.getName(),
                product.getDescription(),
                product.getCategory(),
                product.getPrice(),
                product.getStockQuantity(),
                product.isInStock()
        );
    }
}
