package com.shopsphere.cartservice.cart;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves {@link CartService#addItem}'s core claim: concurrent additions of the same
 * product to the same cart are correctly serialized by {@code ConcurrentHashMap.compute}
 * — no lost updates — without any explicit lock in {@link CartService}. Runs against
 * the real Redis container (docker compose up -d redis), not a mock.
 */
@SpringBootTest
class CartConcurrentAddTest {

    private static final int CONCURRENT_REQUESTS = 50;

    @Autowired
    private CartService cartService;

    private String cartId;

    @AfterEach
    void cleanup() {
        cartService.clearCart(cartId);
    }

    @Test
    void concurrentAddsToTheSameCartAndProductLoseNoUpdates() throws Exception {
        cartId = "cart-concurrent-" + System.nanoTime();
        ExecutorService executor = Executors.newFixedThreadPool(CONCURRENT_REQUESTS);
        CountDownLatch startLatch = new CountDownLatch(1);

        var futures = IntStream.range(0, CONCURRENT_REQUESTS)
                .mapToObj(i -> executor.submit(() -> {
                    startLatch.await();
                    cartService.addItem(cartId, "SKU-CONCURRENT-1", 1);
                    return null;
                }))
                .toList();
        startLatch.countDown();

        for (Future<?> future : futures) {
            future.get();
        }
        executor.shutdown();

        // Every one of the 50 concurrent +1 additions must be reflected — a lost
        // update would show up as a quantity less than 50.
        Cart cart = cartService.getCart(cartId);
        assertThat(cart.getItems()).containsEntry("SKU-CONCURRENT-1", CONCURRENT_REQUESTS);
    }

    @Test
    void concurrentAddsOfDifferentProductsToTheSameCartAllLand() throws Exception {
        cartId = "cart-concurrent-multi-" + System.nanoTime();
        ExecutorService executor = Executors.newFixedThreadPool(CONCURRENT_REQUESTS);
        CountDownLatch startLatch = new CountDownLatch(1);

        var futures = IntStream.range(0, CONCURRENT_REQUESTS)
                .mapToObj(i -> executor.submit(() -> {
                    startLatch.await();
                    cartService.addItem(cartId, "SKU-PRODUCT-" + i, 1);
                    return null;
                }))
                .toList();
        startLatch.countDown();

        for (Future<?> future : futures) {
            future.get();
        }
        executor.shutdown();

        Cart cart = cartService.getCart(cartId);
        assertThat(cart.getItems()).hasSize(CONCURRENT_REQUESTS);
    }
}
