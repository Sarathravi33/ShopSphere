package com.shopsphere.cartservice.cart.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** Request body for {@code POST /api/carts/{cartId}/items}. */
@Schema(description = "Product and quantity to add to the cart")
public record AddItemRequest(
        @NotBlank @Schema(example = "SKU-DEMO-1") String productId,
        @NotNull @Min(1) @Schema(example = "2") Integer quantity
) {
}
