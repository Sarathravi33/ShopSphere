package com.shopsphere.paymentservice.payment;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end HTTP scenarios for the charge/refund contract — the CircuitBreaker and
 * Bulkhead correctness are proven separately (PaymentGatewayCircuitBreakerTest,
 * PaymentGatewayBulkheadIsolationTest), since MockMvc's single-threaded requests can't
 * meaningfully exercise concurrent bulkhead saturation.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class PaymentControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void chargeThenRefundTransitionsToRefunded() throws Exception {
        long orderId = 424242L;

        mockMvc.perform(post("/api/payments/charge").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"orderId": %d, "amount": 25.00}""".formatted(orderId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.approved").value(true));

        mockMvc.perform(post("/api/payments/refund").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"orderId": %d}""".formatted(orderId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.refunded").value(true))
                .andExpect(jsonPath("$.amount").value(25.00));
    }

    @Test
    void refundingAnOrderWithNoApprovedPaymentReturns404() throws Exception {
        mockMvc.perform(post("/api/payments/refund").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"orderId": 999999999}"""))
                .andExpect(status().isNotFound());
    }

    @Test
    void refundingADeclinedOrderReturns404() throws Exception {
        long orderId = 424243L;

        mockMvc.perform(post("/api/payments/charge").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"orderId": %d, "amount": 100000.00}""".formatted(orderId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.approved").value(false));

        mockMvc.perform(post("/api/payments/refund").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"orderId": %d}""".formatted(orderId)))
                .andExpect(status().isNotFound());
    }
}
