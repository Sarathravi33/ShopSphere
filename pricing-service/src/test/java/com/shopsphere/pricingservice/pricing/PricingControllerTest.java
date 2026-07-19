package com.shopsphere.pricingservice.pricing;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class PricingControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void quotesACartWithDiscountAndAddOns() throws Exception {
        String body = """
                {
                  "lineItems": [{"productId": "SKU-1", "unitPrice": 20.00, "quantity": 2}],
                  "discountType": "PERCENTAGE",
                  "discountValue": 10,
                  "addOns": ["GIFT_WRAP"]
                }""";

        mockMvc.perform(post("/api/pricing/quote").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subtotal").value(40.00))
                .andExpect(jsonPath("$.discount").value(4.00))
                .andExpect(jsonPath("$.total").value(39.99));
    }

    @Test
    void rejectsEmptyLineItemsWith400() throws Exception {
        String body = """
                {"lineItems": [], "discountType": "NONE"}""";

        mockMvc.perform(post("/api/pricing/quote").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsPercentageDiscountMissingValueWith400() throws Exception {
        String body = """
                {
                  "lineItems": [{"productId": "SKU-1", "unitPrice": 20.00, "quantity": 1}],
                  "discountType": "PERCENTAGE"
                }""";

        mockMvc.perform(post("/api/pricing/quote").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsInvalidLineItemWith400() throws Exception {
        String body = """
                {
                  "lineItems": [{"productId": "", "unitPrice": -5, "quantity": 0}],
                  "discountType": "NONE"
                }""";

        mockMvc.perform(post("/api/pricing/quote").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
    }
}
