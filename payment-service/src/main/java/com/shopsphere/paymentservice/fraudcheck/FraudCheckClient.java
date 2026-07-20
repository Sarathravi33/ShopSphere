package com.shopsphere.paymentservice.fraudcheck;

import io.github.resilience4j.bulkhead.annotation.Bulkhead;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.concurrent.CompletableFuture;

/**
 * Stands in for a real fraud-check vendor call — always passes, since the point of
 * this exercise is thread-pool isolation from {@link com.shopsphere.paymentservice.gateway.PaymentGatewayClient},
 * not fraud-detection logic. {@code simulatedLatencyMillis} is a real parameter (a
 * genuine vendor call has real latency), not just a test hook — production traffic
 * uses a short constant (see {@code PaymentService}), while tests pass a deliberately
 * long value to saturate this call's own {@code fraudCheck} ThreadPoolBulkhead and
 * prove it never blocks the separate {@code paymentGateway} bulkhead. See docs/adr/0018.
 */
@Component
public class FraudCheckClient {

    @Bulkhead(name = "fraudCheck", type = Bulkhead.Type.THREADPOOL)
    public CompletableFuture<FraudCheckResult> check(Long orderId, BigDecimal amount, long simulatedLatencyMillis) {
        sleepQuietly(simulatedLatencyMillis);
        return CompletableFuture.completedFuture(new FraudCheckResult(true));
    }

    private static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
