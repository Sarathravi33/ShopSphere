package com.shopsphere.shippingservice.shipment;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ShipmentControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ShipmentRepository shipmentRepository;

    @Test
    void getByIdFoundThenCancelTransitionsToCancelled() throws Exception {
        Shipment shipment = shipmentRepository.save(new Shipment(1L, "customer-1", "SimCarrier", "TRACK-1"));

        mockMvc.perform(get("/api/shipments/" + shipment.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CREATED"));

        mockMvc.perform(post("/api/shipments/" + shipment.getId() + "/cancel"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    @Test
    void getByIdUnknownReturns404() throws Exception {
        mockMvc.perform(get("/api/shipments/999999999"))
                .andExpect(status().isNotFound());
    }

    @Test
    void cancellingUnknownShipmentReturns404() throws Exception {
        mockMvc.perform(post("/api/shipments/999999999/cancel"))
                .andExpect(status().isNotFound());
    }
}
