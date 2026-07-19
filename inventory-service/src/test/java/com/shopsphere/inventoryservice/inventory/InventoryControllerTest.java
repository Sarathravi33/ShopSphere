package com.shopsphere.inventoryservice.inventory;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end HTTP scenarios for the (non-concurrent) request/response contract — the
 * concurrency correctness itself is proven by the {@code Inventory*ConcurrencyTest}
 * classes, which call the service layer directly since MockMvc's single-threaded
 * request handling can't exercise real concurrent races meaningfully.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class InventoryControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void createsGetsAndDecrementsAnItem() throws Exception {
        String sku = "SKU-CONTROLLER-TEST-1";
        String createBody = """
                {"sku": "%s", "initialQuantity": 10}""".formatted(sku);

        mockMvc.perform(post("/api/inventory").contentType(MediaType.APPLICATION_JSON).content(createBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.sku").value(sku))
                .andExpect(jsonPath("$.availableQuantity").value(10));

        mockMvc.perform(get("/api/inventory/" + sku))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.availableQuantity").value(10));

        mockMvc.perform(post("/api/inventory/" + sku + "/decrement")
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"quantity": 3}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.availableQuantity").value(7));
    }

    @Test
    void rejectsDuplicateSkuOnCreateWith409() throws Exception {
        String sku = "SKU-CONTROLLER-TEST-DUP";
        String createBody = """
                {"sku": "%s", "initialQuantity": 5}""".formatted(sku);

        mockMvc.perform(post("/api/inventory").contentType(MediaType.APPLICATION_JSON).content(createBody))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/inventory").contentType(MediaType.APPLICATION_JSON).content(createBody))
                .andExpect(status().isConflict());
    }

    @Test
    void rejectsInvalidCreatePayloadWith400() throws Exception {
        mockMvc.perform(post("/api/inventory").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sku": "", "initialQuantity": -1}"""))
                .andExpect(status().isBadRequest());
    }

    @Test
    void getUnknownSkuReturns404() throws Exception {
        mockMvc.perform(get("/api/inventory/SKU-DOES-NOT-EXIST"))
                .andExpect(status().isNotFound());
    }

    @Test
    void decrementingMoreThanAvailableReturns409() throws Exception {
        String sku = "SKU-CONTROLLER-TEST-INSUFFICIENT";
        mockMvc.perform(post("/api/inventory").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sku": "%s", "initialQuantity": 1}""".formatted(sku)))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/inventory/" + sku + "/decrement").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"quantity": 5}"""))
                .andExpect(status().isConflict());
    }

    @Test
    void decrementingUnknownSkuReturns404() throws Exception {
        mockMvc.perform(post("/api/inventory/SKU-DOES-NOT-EXIST/decrement").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"quantity": 1}"""))
                .andExpect(status().isNotFound());
    }

    @Test
    void releasingRestoresPreviouslyDecrementedStock() throws Exception {
        String sku = "SKU-CONTROLLER-TEST-RELEASE";
        mockMvc.perform(post("/api/inventory").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sku": "%s", "initialQuantity": 10}""".formatted(sku)))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/inventory/" + sku + "/decrement").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"quantity": 4}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.availableQuantity").value(6));

        mockMvc.perform(post("/api/inventory/" + sku + "/release").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"quantity": 4}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.availableQuantity").value(10));
    }

    @Test
    void releasingUnknownSkuReturns404() throws Exception {
        mockMvc.perform(post("/api/inventory/SKU-DOES-NOT-EXIST/release").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"quantity": 1}"""))
                .andExpect(status().isNotFound());
    }
}
