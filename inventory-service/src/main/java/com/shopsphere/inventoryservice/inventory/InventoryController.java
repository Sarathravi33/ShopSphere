package com.shopsphere.inventoryservice.inventory;

import com.shopsphere.inventoryservice.inventory.dto.DecrementRequest;
import com.shopsphere.inventoryservice.inventory.dto.InventoryCreateRequest;
import com.shopsphere.inventoryservice.inventory.dto.InventoryItemResponse;
import com.shopsphere.inventoryservice.inventory.dto.ReleaseRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.time.Duration;

/**
 * REST surface for inventory. Only {@link InventoryService#decrementPessimistic} is
 * ever called here for the decrement path — {@code decrementNaive},
 * {@code decrementSynchronizedInProcess}, and {@code decrementOptimistic} exist purely
 * for their respective tests (see {@link InventoryService}'s Javadoc).
 */
@RestController
@RequestMapping("/api/inventory")
@Tag(name = "Inventory", description = "Authoritative stock counts and concurrency-safe decrements")
public class InventoryController {

    private final InventoryService inventoryService;
    private final SkuAdmissionGate skuAdmissionGate;
    private final Duration gateTimeout;

    public InventoryController(
            InventoryService inventoryService,
            SkuAdmissionGate skuAdmissionGate,
            @Value("${inventory.admission-gate.timeout-millis:200}") long gateTimeoutMillis
    ) {
        this.inventoryService = inventoryService;
        this.skuAdmissionGate = skuAdmissionGate;
        this.gateTimeout = Duration.ofMillis(gateTimeoutMillis);
    }

    /**
     * Registers a new SKU's initial stock count.
     *
     * @throws ResponseStatusException 409 if the SKU already exists
     */
    @PostMapping
    @Operation(summary = "Register a new SKU's stock count")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Created"),
            @ApiResponse(responseCode = "400", description = "Validation failed"),
            @ApiResponse(responseCode = "409", description = "SKU already has a stock count")
    })
    public ResponseEntity<InventoryItemResponse> create(@Valid @RequestBody InventoryCreateRequest request) {
        // Same pattern as catalog-service's ProductController.create — pre-check for a
        // clear 409, unique constraint as the actual race-safe guarantee.
        if (existsAlready(request.sku())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Inventory item for sku " + request.sku() + " already exists");
        }
        InventoryItem item;
        try {
            item = inventoryService.create(request.sku(), request.initialQuantity());
        } catch (DataIntegrityViolationException raceLostToConcurrentInsert) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Inventory item for sku " + request.sku() + " already exists");
        }
        return ResponseEntity.created(URI.create("/api/inventory/" + item.getSku())).body(InventoryItemResponse.from(item));
    }

    /**
     * Fetches the current stock count for a SKU.
     *
     * @throws ResponseStatusException 404 if no stock count exists for this SKU
     */
    @GetMapping("/{sku}")
    @Operation(summary = "Get current stock count")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Found"),
            @ApiResponse(responseCode = "404", description = "No stock count for this SKU")
    })
    public InventoryItemResponse getBySku(@PathVariable String sku) {
        return InventoryItemResponse.from(inventoryService.getBySku(sku));
    }

    /**
     * Decrements stock for a SKU — the one concurrency-safe path, gated by
     * {@link SkuAdmissionGate} in front of {@link InventoryService#decrementPessimistic}.
     *
     * @throws ResponseStatusException 404 (no such SKU), 409 (insufficient stock), or
     *                                 429 (gate timed out — high contention on this SKU, retry)
     */
    @PostMapping("/{sku}/decrement")
    @Operation(summary = "Decrement stock (concurrency-safe)", description = "Gated by a per-SKU fail-fast admission lock in front of a pessimistic DB row lock — see docs/adr/0009 and docs/adr/0010.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Decremented; response has the remaining quantity"),
            @ApiResponse(responseCode = "404", description = "No stock count for this SKU"),
            @ApiResponse(responseCode = "409", description = "Insufficient stock"),
            @ApiResponse(responseCode = "429", description = "Admission gate timed out — another request for this SKU is in flight, retry")
    })
    public InventoryItemResponse decrement(@PathVariable String sku, @Valid @RequestBody DecrementRequest request) {
        try {
            DecrementResult result = skuAdmissionGate
                    .withGate(sku, gateTimeout, () -> inventoryService.decrementPessimistic(sku, request.quantity()))
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                            "Too much concurrent activity on sku " + sku + " right now — retry shortly"));

            return switch (result) {
                case DecrementResult.Success success -> new InventoryItemResponse(sku, success.remainingQuantity());
                case DecrementResult.InsufficientStock insufficient -> throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Insufficient stock for sku " + sku + ": requested " + insufficient.requestedQuantity()
                                + ", available " + insufficient.availableQuantity());
            };
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Interrupted while waiting for sku " + sku);
        }
    }

    /**
     * Releases previously-reserved stock back to available — the Saga compensation
     * counterpart to {@link #decrement}, called by order-service when a later step in
     * the checkout saga fails after inventory was already reserved.
     *
     * @throws ResponseStatusException 404 if no stock count exists for this SKU
     */
    @PostMapping("/{sku}/release")
    @Operation(summary = "Release previously-reserved stock (Saga compensation)", description = "Compensating action for a prior decrement — see docs/adr/0014 (Saga orchestration).")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Released; response has the new available quantity"),
            @ApiResponse(responseCode = "404", description = "No stock count for this SKU")
    })
    public InventoryItemResponse release(@PathVariable String sku, @Valid @RequestBody ReleaseRequest request) {
        int remaining = inventoryService.increment(sku, request.quantity());
        return new InventoryItemResponse(sku, remaining);
    }

    private boolean existsAlready(String sku) {
        try {
            inventoryService.getBySku(sku);
            return true;
        } catch (ResponseStatusException notFound) {
            return false;
        }
    }
}
