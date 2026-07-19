package com.shopsphere.orderservice.order;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Deliberately <b>not</b> {@code @Transactional} — {@link OrderService#createOrder} in
 * {@link #seedOrder()} commits and closes its own session before the test method's
 * MockMvc call runs, exactly like a real create-then-later-read across two separate
 * HTTP requests in production. This is what makes {@code getByIdReturnsOrderWithItems}
 * a genuine regression test for the {@code LazyInitializationException} this project
 * first hit here: {@code OrderRepository}'s plain {@code findById} followed by
 * touching {@code items} outside a transaction (with {@code open-in-view: false})
 * threw exactly that, fixed by {@code findWithItemsById}'s {@code @EntityGraph} — see
 * docs/adr/0007's N+1 write-up for the same technique applied first in catalog-service.
 */
@SpringBootTest
@AutoConfigureMockMvc
class OrderControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private OrderService orderService;

    @Autowired
    private OrderRepository orderRepository;

    private Long seededOrderId;

    @AfterEach
    void cleanUp() {
        if (seededOrderId != null) {
            orderRepository.deleteById(seededOrderId);
        }
    }

    @Test
    void getByIdReturnsOrderWithItemsWithoutLazyInitializationException() throws Exception {
        Order order = seedOrder();

        mockMvc.perform(get("/api/orders/" + order.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(order.getId()))
                .andExpect(jsonPath("$.customerId").value("customer-controller-test"))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].productId").value("SKU-CTRL-TEST-1"))
                .andExpect(jsonPath("$.items[0].quantity").value(2));
    }

    @Test
    void getByIdUnknownReturns404() throws Exception {
        mockMvc.perform(get("/api/orders/999999999"))
                .andExpect(status().isNotFound());
    }

    private Order seedOrder() {
        Order order = orderService.createOrder(
                "customer-controller-test",
                List.of(new OrderItem("SKU-CTRL-TEST-1", 2, new BigDecimal("9.99"))),
                new BigDecimal("19.98"),
                false);
        seededOrderId = order.getId();
        return order;
    }
}
