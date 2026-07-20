package com.shopsphere.paymentservice.payment;

import com.shopsphere.paymentservice.gateway.PaymentGatewayUnavailableException;
import com.shopsphere.paymentservice.payment.dto.ChargeRequest;
import com.shopsphere.paymentservice.payment.dto.ChargeResponse;
import com.shopsphere.paymentservice.payment.dto.RefundRequest;
import com.shopsphere.paymentservice.payment.dto.RefundResponse;
import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

/**
 * REST surface for charging an order. Every resilience-related failure mode gets its
 * own status code — a caller (order-service's Saga) needs to tell "the gateway is
 * unhealthy right now, don't bother retrying immediately" (503) apart from "we're
 * simply over capacity, retry shortly" (429) apart from "this one call failed" (502).
 */
@RestController
@RequestMapping("/api/payments")
@Tag(name = "Payments", description = "Charges an order through a simulated gateway behind a CircuitBreaker and ThreadPoolBulkhead")
public class PaymentController {

    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @PostMapping("/charge")
    @Operation(summary = "Charge an order", description = "Runs a fraud-check then the gateway charge, each isolated in its own ThreadPoolBulkhead — see docs/adr/0018.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Charge attempted — check `approved`; a business decline is still 200"),
            @ApiResponse(responseCode = "400", description = "Validation failed"),
            @ApiResponse(responseCode = "429", description = "A bulkhead (fraud-check or gateway) is at capacity — retry shortly"),
            @ApiResponse(responseCode = "502", description = "The gateway call itself failed (a single transient failure)"),
            @ApiResponse(responseCode = "503", description = "The gateway CircuitBreaker is open — the gateway has been failing too often, don't retry immediately")
    })
    public ChargeResponse charge(@Valid @RequestBody ChargeRequest request) {
        Payment payment = paymentService.charge(request.orderId(), request.amount());
        return new ChargeResponse(payment.getId(), payment.getStatus() == PaymentStatus.APPROVED, payment.getGatewayTransactionId());
    }

    /**
     * Refunds the most recent approved charge for an order — the Saga's compensation
     * when shipment creation (Phase 7) fails after payment already succeeded.
     *
     * @throws ResponseStatusException 404 if there's no approved payment for this order
     */
    @PostMapping("/refund")
    @Operation(summary = "Refund an order's most recent approved charge", description = "The Saga's compensation for a payment that succeeded before a later step (shipment creation) failed.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Refunded"),
            @ApiResponse(responseCode = "404", description = "No approved payment exists for this order")
    })
    public RefundResponse refund(@Valid @RequestBody RefundRequest request) {
        Payment payment = paymentService.refund(request.orderId());
        return new RefundResponse(payment.getId(), payment.getAmount(), payment.getStatus() == PaymentStatus.REFUNDED);
    }

    @ExceptionHandler(CallNotPermittedException.class)
    public ResponseEntity<Map<String, String>> handleCircuitOpen(CallNotPermittedException e) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of("error", "Payment gateway circuit is open — try again shortly"));
    }

    @ExceptionHandler(BulkheadFullException.class)
    public ResponseEntity<Map<String, String>> handleBulkheadFull(BulkheadFullException e) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .body(Map.of("error", "Too much concurrent payment activity right now — retry shortly"));
    }

    @ExceptionHandler(PaymentGatewayUnavailableException.class)
    public ResponseEntity<Map<String, String>> handleGatewayFailure(PaymentGatewayUnavailableException e) {
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(Map.of("error", e.getMessage()));
    }
}
