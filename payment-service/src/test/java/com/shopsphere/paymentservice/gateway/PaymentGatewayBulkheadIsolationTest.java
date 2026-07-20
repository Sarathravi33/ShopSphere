package com.shopsphere.paymentservice.gateway;

import com.shopsphere.paymentservice.fraudcheck.FraudCheckClient;
import com.shopsphere.paymentservice.fraudcheck.FraudCheckResult;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves the reason {@code paymentGateway} and {@code fraudCheck} each get their own
 * {@code ThreadPoolBulkhead} (see docs/adr/0018): a slow fraud-check vendor must never
 * be able to starve the gateway's own capacity. {@code fraudCheck} is tuned to
 * core=max=2 threads + queue=2 (capacity 4); this test saturates it with 6
 * deliberately slow (2s) calls — 2 rejected outright, proving the bulkhead really is
 * bounded — then fires 4 concurrent gateway charges and proves they complete in a
 * small fraction of that 2s, because they run on {@code paymentGateway}'s entirely
 * separate pool.
 *
 * <p>Resilience4j's {@code @Bulkhead(type = THREADPOOL)} aspect never throws
 * synchronously on rejection — it always returns a {@code CompletableFuture}, already
 * completed exceptionally with {@code BulkheadFullException} if rejected. Since
 * rejection happens synchronously inside the aspect before that future is handed
 * back, {@code future.isCompletedExceptionally()} is checkable immediately, with no
 * need to wait out the 2s simulated latency to know which calls were accepted.
 */
@SpringBootTest
class PaymentGatewayBulkheadIsolationTest {

    private static final long SLOW_FRAUD_CHECK_LATENCY_MILLIS = 2000;

    @Autowired
    private FraudCheckClient fraudCheckClient;

    @Autowired
    private PaymentGatewayClient paymentGatewayClient;

    @Test
    void slowSaturatedFraudCheckPoolDoesNotBlockTheGatewayPool() throws Exception {
        List<CompletableFuture<FraudCheckResult>> acceptedFraudCalls = new ArrayList<>();
        int rejectedCount = 0;

        // fraudCheck capacity is 2 running + 2 queued = 4; submitting 6 must reject 2.
        for (int i = 0; i < 6; i++) {
            CompletableFuture<FraudCheckResult> future = fraudCheckClient.check(8000L + i, BigDecimal.TEN, SLOW_FRAUD_CHECK_LATENCY_MILLIS);
            if (future.isCompletedExceptionally()) {
                rejectedCount++;
            } else {
                acceptedFraudCalls.add(future);
            }
        }
        assertThat(acceptedFraudCalls).as("2 running + 2 queued should be accepted").hasSize(4);
        assertThat(rejectedCount).as("the remaining 2 of 6 should be rejected — the bulkhead is genuinely bounded").isEqualTo(2);

        // While fraudCheck's pool + queue are still full of 2s-long work, the entirely
        // separate paymentGateway pool must serve normally.
        long start = System.nanoTime();
        List<CompletableFuture<GatewayResult>> gatewayCalls = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            gatewayCalls.add(paymentGatewayClient.charge(7000L + i, new BigDecimal("10.00")));
        }
        CompletableFuture.allOf(gatewayCalls.toArray(new CompletableFuture[0])).get(1, TimeUnit.SECONDS);
        long elapsedMillis = (System.nanoTime() - start) / 1_000_000;

        assertThat(elapsedMillis)
                .as("gateway calls must complete quickly, nowhere near the fraud-check pool's 2s latency — proves separate thread pools")
                .isLessThan(SLOW_FRAUD_CHECK_LATENCY_MILLIS / 2);
        for (CompletableFuture<GatewayResult> call : gatewayCalls) {
            assertThat(call.get().approved()).isTrue();
        }

        // Let the slow fraud-check calls finish so no background work outlives the test.
        CompletableFuture.allOf(acceptedFraudCalls.toArray(new CompletableFuture[0])).get(5, TimeUnit.SECONDS);
    }
}
