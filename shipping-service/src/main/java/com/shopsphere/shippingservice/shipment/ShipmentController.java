package com.shopsphere.shippingservice.shipment;

import com.shopsphere.shippingservice.shipment.dto.ShipmentResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Read access to shipments created by {@link ShipmentRequestListener}, plus the
 * compensation primitive ({@code cancel}) the Phase 7 concept checklist asks for. Not
 * automatically invoked by this project's own checkout Saga — see docs/adr/0019 for
 * why a failed shipment request has nothing to cancel — but a real, working endpoint
 * for whichever later step (or human operator) needs to reverse an
 * already-created shipment.
 */
@RestController
@RequestMapping("/api/shipments")
@Tag(name = "Shipments", description = "Shipments created asynchronously from shipment-requests, plus the cancel compensation primitive")
public class ShipmentController {

    private final ShipmentRepository shipmentRepository;
    private final ShipmentService shipmentService;

    public ShipmentController(ShipmentRepository shipmentRepository, ShipmentService shipmentService) {
        this.shipmentRepository = shipmentRepository;
        this.shipmentService = shipmentService;
    }

    /**
     * Fetches a shipment by id.
     *
     * @throws ResponseStatusException 404 if no shipment exists with this id
     */
    @GetMapping("/{id}")
    @Operation(summary = "Get a shipment by id")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Found"),
            @ApiResponse(responseCode = "404", description = "No shipment with this id")
    })
    public ShipmentResponse getById(@PathVariable Long id) {
        return ShipmentResponse.from(shipmentRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No shipment with id " + id)));
    }

    /**
     * Cancels a shipment — the compensation primitive.
     *
     * @throws ResponseStatusException 404 if no shipment exists with this id
     */
    @PostMapping("/{id}/cancel")
    @Operation(summary = "Cancel a shipment (compensation primitive)")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Cancelled"),
            @ApiResponse(responseCode = "404", description = "No shipment with this id")
    })
    public ShipmentResponse cancel(@PathVariable Long id) {
        return ShipmentResponse.from(shipmentService.cancel(id));
    }
}
