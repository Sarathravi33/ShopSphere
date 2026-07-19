package com.shopsphere.cartservice.cart;

import com.shopsphere.cartservice.cart.dto.AddItemRequest;
import com.shopsphere.cartservice.cart.dto.CartResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST surface for the cart. Every mutation goes through {@link CartService}'s
 * {@code ConcurrentHashMap.compute} path — see that class's Javadoc for why that
 * specifically (not a lock, not {@code synchronized}) is what makes concurrent
 * requests for the same cart safe without serializing unrelated carts behind it.
 */
@RestController
@RequestMapping("/api/carts")
@Tag(name = "Carts", description = "Server-side shopping cart backed by Redis with a ConcurrentHashMap write-through cache")
public class CartController {

    private final CartService cartService;

    public CartController(CartService cartService) {
        this.cartService = cartService;
    }

    @GetMapping("/{cartId}")
    @Operation(summary = "Get a cart", description = "Never 404s — an unseen cartId is just an empty cart.")
    @ApiResponses({@ApiResponse(responseCode = "200", description = "The cart (possibly empty)")})
    public CartResponse getCart(@PathVariable String cartId) {
        return CartResponse.from(cartService.getCart(cartId));
    }

    @PostMapping("/{cartId}/items")
    @Operation(summary = "Add an item to the cart", description = "Adds to the existing quantity if the product is already in the cart.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Updated cart"),
            @ApiResponse(responseCode = "400", description = "Validation failed (blank productId / non-positive quantity)")
    })
    public CartResponse addItem(@PathVariable String cartId, @Valid @RequestBody AddItemRequest request) {
        return CartResponse.from(cartService.addItem(cartId, request.productId(), request.quantity()));
    }

    @DeleteMapping("/{cartId}/items/{productId}")
    @Operation(summary = "Remove an item from the cart")
    @ApiResponses({@ApiResponse(responseCode = "200", description = "Updated cart")})
    public CartResponse removeItem(@PathVariable String cartId, @PathVariable String productId) {
        return CartResponse.from(cartService.removeItem(cartId, productId));
    }

    @DeleteMapping("/{cartId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Clear the cart")
    @ApiResponses({@ApiResponse(responseCode = "204", description = "Cart cleared")})
    public void clearCart(@PathVariable String cartId) {
        cartService.clearCart(cartId);
    }
}
