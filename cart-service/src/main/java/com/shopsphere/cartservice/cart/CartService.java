package com.shopsphere.cartservice.cart;

import org.springframework.stereotype.Service;

import java.util.concurrent.ConcurrentHashMap;

/**
 * The Phase 2 exercise, concretely: a local {@link ConcurrentHashMap} sits in front of
 * Redis as a write-through cache, and every mutation goes through
 * {@link ConcurrentHashMap#compute}/{@link ConcurrentHashMap#computeIfAbsent} —
 * <b>not</b> an external {@code synchronized} block or a
 * {@code Collections.synchronizedMap} wrapper.
 *
 * <p>Why that matters: {@code compute} holds its lock scoped to the specific bin
 * {@code cartId} hashes to, for the duration of the remapping function. Two concurrent
 * {@link #addItem} calls for the <em>same</em> cart are correctly serialized (no lost
 * updates) — but two calls for <em>different</em> carts proceed independently, with no
 * contention between them, because they very likely land in different bins. A single
 * external lock (or a {@code synchronized} method, or
 * {@code Collections.synchronizedMap}) would serialize <em>every</em> cart through one
 * lock regardless of which cart is actually being touched. See
 * docs/adr/0011-cart-concurrent-map-choice.md and concepts.md's "HashMap Internals"
 * section for the bucket-level mechanics this relies on.
 */
@Service
public class CartService {

    private final ConcurrentHashMap<String, Cart> localCache = new ConcurrentHashMap<>();
    private final CartRedisStore redisStore;

    public CartService(CartRedisStore redisStore) {
        this.redisStore = redisStore;
    }

    /**
     * Returns the cart, populating the local cache from Redis on a cache miss
     * (cache-aside read). Never returns null — an unseen {@code cartId} is just an
     * empty cart, not an error; nothing is written to Redis until the first mutation.
     */
    public Cart getCart(String cartId) {
        return localCache.computeIfAbsent(cartId, id -> redisStore.find(id).orElseGet(() -> new Cart(id)));
    }

    /**
     * Adds {@code quantity} of {@code productId} to the cart, creating the cart if it
     * doesn't exist yet. The entire read-modify-write-through sequence happens inside
     * {@code compute}'s remapping function, so it's atomic with respect to any other
     * thread computing on the same {@code cartId} — including a concurrent
     * {@link #removeItem} or {@link #getCart} cache-population call.
     */
    public Cart addItem(String cartId, String productId, int quantity) {
        return localCache.compute(cartId, (id, existingCart) -> {
            Cart cart = existingCart != null ? existingCart : redisStore.find(id).orElseGet(() -> new Cart(id));
            cart.addItem(productId, quantity);
            redisStore.save(cart); // write-through: persisted before compute() releases its lock on this bin
            return cart;
        });
    }

    public Cart removeItem(String cartId, String productId) {
        return localCache.compute(cartId, (id, existingCart) -> {
            Cart cart = existingCart != null ? existingCart : redisStore.find(id).orElseGet(() -> new Cart(id));
            cart.removeItem(productId);
            redisStore.save(cart);
            return cart;
        });
    }

    public void clearCart(String cartId) {
        localCache.remove(cartId);
        redisStore.delete(cartId);
    }
}
