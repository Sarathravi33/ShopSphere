package com.shopsphere.paymentservice.gateway;

import io.github.resilience4j.bulkhead.annotation.Bulkhead;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.concurrent.CompletableFuture;

/**
 * Stands in for a real external payment gateway — a real integration is out of scope
 * for this exercise, whose point is the resilience patterns wrapped around the call,
 * not a third-party HTTP contract. Two failure modes are deliberately distinct:
 * {@link #FORCED_FAILURE_SENTINEL} simulates the gateway itself being unavailable (an
 * exception, counted by the {@code paymentGateway} CircuitBreaker), while
 * {@link #DECLINE_SENTINEL} simulates a normal business decline (a
 * {@link GatewayResult} with {@code approved=false}, not a failure at all — a
 * CircuitBreaker must not treat "your card was declined" as gateway unhealthiness).
 *
 * <p>{@code @Bulkhead(type = THREADPOOL)} gives this call its own bounded executor,
 * entirely separate from {@link com.shopsphere.paymentservice.fraudcheck.FraudCheckClient}'s
 * pool — see docs/adr/0018 for why a slow fraud-check vendor must never be able to
 * starve gateway capacity. {@code @CircuitBreaker} on the same method is what makes
 * repeated gateway failures fail fast instead of every caller retrying a doomed call.
 */
@Component
public class PaymentGatewayClient {

    public static final BigDecimal FORCED_FAILURE_SENTINEL = new BigDecimal("666.66");
    public static final BigDecimal DECLINE_SENTINEL = new BigDecimal("100000.00");

    @Bulkhead(name = "paymentGateway", type = Bulkhead.Type.THREADPOOL)
    @CircuitBreaker(name = "paymentGateway")
    public CompletableFuture<GatewayResult> charge(Long orderId, BigDecimal amount) {
        if (amount.compareTo(FORCED_FAILURE_SENTINEL) == 0) {
            throw new PaymentGatewayUnavailableException("Simulated gateway outage for order " + orderId);
        }
        boolean approved = amount.compareTo(DECLINE_SENTINEL) < 0;
        return CompletableFuture.completedFuture(
                new GatewayResult(approved, approved ? "gw-txn-" + orderId : null));
    }
}
