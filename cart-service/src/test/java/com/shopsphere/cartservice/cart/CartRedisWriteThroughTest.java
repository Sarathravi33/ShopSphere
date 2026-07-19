package com.shopsphere.cartservice.cart;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves the write-through actually reaches Redis, rather than just living in the
 * local {@code ConcurrentHashMap} — the same "second instance" technique used in
 * inventory-service's concurrency tests, here proving persistence instead of a lock's
 * scope. A second, independently-constructed {@link CartService} (its own, empty
 * local cache) standing in for a second deployed instance of this service must be
 * able to retrieve a cart the first instance saved.
 */
@SpringBootTest
class CartRedisWriteThroughTest {

    @Autowired
    private CartService firstInstance;
    @Autowired
    private CartRedisStore redisStore;

    private String cartId;

    @AfterEach
    void cleanup() {
        redisStore.delete(cartId);
    }

    @Test
    void aSecondInstanceWithAnEmptyLocalCacheSeesTheFirstInstancesWrite() {
        cartId = "cart-writethrough-" + System.nanoTime();
        firstInstance.addItem(cartId, "SKU-WRITETHROUGH-1", 3);

        // Fresh instance, its own empty ConcurrentHashMap — nothing cached locally, so
        // this can only succeed by actually reading Redis.
        CartService secondInstance = new CartService(redisStore);

        Cart cart = secondInstance.getCart(cartId);
        assertThat(cart.getItems()).containsEntry("SKU-WRITETHROUGH-1", 3);
    }
}
