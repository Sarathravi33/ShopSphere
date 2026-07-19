package com.shopsphere.orderservice.order;

import com.shopsphere.orderservice.checkout.CheckoutFanOutService;
import com.shopsphere.orderservice.client.pricing.PricingRejectedException;
import com.shopsphere.orderservice.order.dto.OrderResponse;
import com.shopsphere.orderservice.saga.SagaFailedException;
import com.shopsphere.orderservice.saga.dto.CheckoutRequest;
import com.shopsphere.orderservice.saga.dto.CheckoutResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

/**
 * REST surface for the checkout Saga (see docs/adr/0014) and read access to its
 * result. Every reason a checkout can fail — pricing rejection before anything is
 * reserved, or a Saga failure after compensation has already run — is translated to a
 * client-meaningful status here rather than surfacing as a generic 500.
 */
@RestController
@RequestMapping("/api/orders")
@Tag(name = "Orders", description = "The checkout Saga: pricing, inventory reservation, payment, and shipment")
public class OrderController {

    private final CheckoutFanOutService checkoutFanOutService;
    private final OrderRepository orderRepository;

    public OrderController(CheckoutFanOutService checkoutFanOutService, OrderRepository orderRepository) {
        this.checkoutFanOutService = checkoutFanOutService;
        this.orderRepository = orderRepository;
    }

    /**
     * Runs the checkout Saga to completion.
     *
     * @throws PricingRejectedException if pricing-service rejects the request (400) —
     *                                   nothing was reserved, nothing to compensate
     * @throws SagaFailedException      if a later step failed and was fully
     *                                   compensated (422)
     */
    @PostMapping("/checkout")
    @Operation(summary = "Run the checkout Saga", description = "Quotes pricing, reserves inventory, charges payment, and creates a shipment — compensates in reverse order on failure. See docs/adr/0014.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Order completed"),
            @ApiResponse(responseCode = "400", description = "Validation failed, or pricing-service rejected the request"),
            @ApiResponse(responseCode = "422", description = "The Saga failed and was fully compensated — the order is CANCELLED")
    })
    public CheckoutResult checkout(@Valid @RequestBody CheckoutRequest request) {
        return checkoutFanOutService.submit(request);
    }

    /**
     * Fetches an order and its current Saga status.
     *
     * @throws ResponseStatusException 404 if no order exists with this id
     */
    @GetMapping("/{id}")
    @Operation(summary = "Get an order by id")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Found"),
            @ApiResponse(responseCode = "404", description = "No order with this id")
    })
    public OrderResponse getById(@PathVariable Long id) {
        return OrderResponse.from(orderRepository.findWithItemsById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No order with id " + id)));
    }

    @ExceptionHandler(SagaFailedException.class)
    public ResponseEntity<Map<String, String>> handleSagaFailed(SagaFailedException e) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).body(Map.of("error", e.getMessage()));
    }

    @ExceptionHandler(PricingRejectedException.class)
    public ResponseEntity<Map<String, String>> handlePricingRejected(PricingRejectedException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("error", e.getMessage()));
    }
}
