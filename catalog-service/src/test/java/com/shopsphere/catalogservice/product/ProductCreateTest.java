package com.shopsphere.catalogservice.product;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Exercises {@code POST /api/products} over real HTTP (MockMvc), including the two
 * failure modes: validation and duplicate SKU — this is the same contract the Postman
 * collection drives manually.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ProductCreateTest {

    @Autowired
    private MockMvc mockMvc;

    private static final String VALID_BODY = """
            {
              "sku": "SKU-CREATE-TEST-1",
              "name": "Test Product",
              "description": "Created by ProductCreateTest",
              "category": "test-category",
              "price": 9.99,
              "stockQuantity": 5
            }""";

    @Test
    void createsProductAndReturns201WithLocation() throws Exception {
        mockMvc.perform(post("/api/products").contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/products/SKU-CREATE-TEST-1"))
                .andExpect(jsonPath("$.sku").value("SKU-CREATE-TEST-1"))
                .andExpect(jsonPath("$.inStock").value(true));

        mockMvc.perform(get("/api/products/SKU-CREATE-TEST-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Test Product"));
    }

    @Test
    void rejectsDuplicateSkuWith409() throws Exception {
        mockMvc.perform(post("/api/products").contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/products").contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isConflict());
    }

    @Test
    void rejectsInvalidPayloadWith400() throws Exception {
        String blankSkuBody = """
                {"sku":"","name":"Name","category":"cat","price":10,"stockQuantity":1}""";

        mockMvc.perform(post("/api/products").contentType(MediaType.APPLICATION_JSON).content(blankSkuBody))
                .andExpect(status().isBadRequest());
    }
}
