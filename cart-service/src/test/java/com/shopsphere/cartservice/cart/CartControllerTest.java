package com.shopsphere.cartservice.cart;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end HTTP scenarios for the request/response contract — the concurrency
 * correctness itself is proven by {@link CartConcurrentAddTest} (real concurrent
 * threads; MockMvc's single-threaded handling can't exercise that meaningfully).
 */
@SpringBootTest
@AutoConfigureMockMvc
class CartControllerTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private CartService cartService;

    private String cartId;

    @AfterEach
    void cleanup() {
        if (cartId != null) {
            cartService.clearCart(cartId);
        }
    }

    @Test
    void getUnseenCartReturnsAnEmptyCartNotA404() throws Exception {
        cartId = "cart-controller-empty-" + System.nanoTime();

        mockMvc.perform(get("/api/carts/" + cartId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cartId").value(cartId))
                .andExpect(jsonPath("$.items").isEmpty());
    }

    @Test
    void addsGetsRemovesAndClearsACart() throws Exception {
        cartId = "cart-controller-flow-" + System.nanoTime();

        mockMvc.perform(post("/api/carts/" + cartId + "/items").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productId": "SKU-A", "quantity": 2}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.SKU-A").value(2));

        mockMvc.perform(post("/api/carts/" + cartId + "/items").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productId": "SKU-A", "quantity": 3}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.SKU-A").value(5)); // merged, not overwritten

        mockMvc.perform(get("/api/carts/" + cartId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.SKU-A").value(5));

        mockMvc.perform(delete("/api/carts/" + cartId + "/items/SKU-A"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.SKU-A").doesNotExist());

        mockMvc.perform(delete("/api/carts/" + cartId))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/carts/" + cartId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty());
    }

    @Test
    void rejectsInvalidAddItemPayloadWith400() throws Exception {
        cartId = "cart-controller-invalid-" + System.nanoTime();

        mockMvc.perform(post("/api/carts/" + cartId + "/items").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productId": "", "quantity": 0}"""))
                .andExpect(status().isBadRequest());
    }
}
