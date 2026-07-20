package com.shopsphere.paymentservice.payment;

import com.shopsphere.paymentservice.fraudcheck.FraudCheckClient;
import com.shopsphere.paymentservice.gateway.GatewayResult;
import com.shopsphere.paymentservice.gateway.PaymentGatewayClient;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Runs the fraud-check then the gateway charge, each through its own
 * {@code ThreadPoolBulkhead}-backed call, and persists the outcome. Deliberately
 * <em>not</em> {@code @Transactional} — the only database write is the single
 * {@code save} at the end, after both async calls have already returned; wrapping the
 * whole method (and therefore the blocking waits on other threads) in one transaction
 * would hold a connection open for no reason, the same principle order-service's Saga
 * follows (see docs/adr/0014).
 */
@Service
public class PaymentService {

    /** A real vendor call has real latency; production traffic uses a short, fixed simulated value. */
    private static final long FRAUD_CHECK_LATENCY_MILLIS = 50;
    private static final Duration CALL_TIMEOUT = Duration.ofSeconds(10);

    private final FraudCheckClient fraudCheckClient;
    private final PaymentGatewayClient paymentGatewayClient;
    private final PaymentRepository paymentRepository;

    public PaymentService(FraudCheckClient fraudCheckClient, PaymentGatewayClient paymentGatewayClient, PaymentRepository paymentRepository) {
        this.fraudCheckClient = fraudCheckClient;
        this.paymentGatewayClient = paymentGatewayClient;
        this.paymentRepository = paymentRepository;
    }

    /**
     * @throws io.github.resilience4j.circuitbreaker.CallNotPermittedException if the
     *         {@code paymentGateway} circuit is open
     * @throws io.github.resilience4j.bulkhead.BulkheadFullException            if either
     *         call's bulkhead (pool + queue) is saturated
     * @throws com.shopsphere.paymentservice.gateway.PaymentGatewayUnavailableException
     *         if the simulated gateway call itself failed
     */
    public Payment charge(Long orderId, BigDecimal amount) {
        await(fraudCheckClient.check(orderId, amount, FRAUD_CHECK_LATENCY_MILLIS));
        GatewayResult gatewayResult = await(paymentGatewayClient.charge(orderId, amount));

        Payment payment = new Payment(
                orderId,
                amount,
                gatewayResult.approved() ? PaymentStatus.APPROVED : PaymentStatus.DECLINED,
                gatewayResult.transactionId());
        return paymentRepository.save(payment);
    }

    /**
     * Refunds the most recent approved charge for an order — the Saga's compensation
     * when a later step (shipment creation, Phase 7) fails after payment already
     * succeeded. Unlike {@link #charge}, this doesn't need its own resilience wrapping:
     * CircuitBreaker/Bulkhead (docs/adr/0018) exist to protect the gateway call itself
     * from cascading failure under load, a concern this internal state transition
     * doesn't share.
     *
     * @throws ResponseStatusException 404 if there's no approved payment for this order
     */
    @Transactional
    public Payment refund(Long orderId) {
        Payment payment = paymentRepository.findFirstByOrderIdAndStatusOrderByIdDesc(orderId, PaymentStatus.APPROVED)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No approved payment to refund for order " + orderId));
        payment.markRefunded();
        return paymentRepository.save(payment);
    }

    private <T> T await(CompletableFuture<T> future) {
        try {
            return future.get(CALL_TIMEOUT.toSeconds(), TimeUnit.SECONDS);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof RuntimeException runtimeCause) {
                throw runtimeCause;
            }
            throw new IllegalStateException("Unexpected checked exception from a resilience-wrapped call", e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for a resilience-wrapped call", e);
        } catch (TimeoutException e) {
            throw new IllegalStateException("Timed out waiting for a resilience-wrapped call", e);
        }
    }
}
