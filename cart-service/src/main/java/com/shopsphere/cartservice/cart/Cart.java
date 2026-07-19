package com.shopsphere.cartservice.cart;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A shopping cart: just a map of productId -> quantity. Plain, mutable, JSON-friendly
 * (Jackson needs the no-arg constructor and setters for round-tripping through Redis —
 * see {@link CartRedisStore}). Not a JPA entity; this service has no database, only
 * Redis.
 *
 * <p>{@link LinkedHashMap} preserves insertion order — purely cosmetic (predictable
 * item ordering in responses/tests), not a correctness requirement.
 */
public class Cart {

    private String cartId;
    private Map<String, Integer> items = new LinkedHashMap<>();

    /** No-arg constructor required for Jackson deserialization from Redis. */
    public Cart() {
    }

    public Cart(String cartId) {
        this.cartId = cartId;
    }

    /** Adds to the existing quantity for {@code productId} if present, otherwise sets it. */
    public void addItem(String productId, int quantity) {
        items.merge(productId, quantity, Integer::sum);
    }

    public void removeItem(String productId) {
        items.remove(productId);
    }

    public String getCartId() {
        return cartId;
    }

    public void setCartId(String cartId) {
        this.cartId = cartId;
    }

    public Map<String, Integer> getItems() {
        return items;
    }

    public void setItems(Map<String, Integer> items) {
        this.items = items;
    }
}
