package com.shopsphere.cartservice.cart.dto;

import com.shopsphere.cartservice.cart.Cart;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.Map;

/** Read-facing view of a {@link Cart}. */
@Schema(description = "A shopping cart and its line items")
public record CartResponse(
        @Schema(example = "cart-123") String cartId,
        @Schema(description = "productId -> quantity") Map<String, Integer> items
) {
    public static CartResponse from(Cart cart) {
        return new CartResponse(cart.getCartId(), cart.getItems());
    }
}
