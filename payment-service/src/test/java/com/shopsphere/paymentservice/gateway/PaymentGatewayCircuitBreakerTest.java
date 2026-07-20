package com.shopsphere.paymentservice.gateway;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves the {@code paymentGateway} CircuitBreaker's real, tuned thresholds (see
 * docs/adr/0018): {@code minimum-number-of-calls=5}, {@code failure-rate-threshold=50%}.
 * Five consecutive forced-failure calls hit both the minimum sample size and a 100%
 * failure rate, which must open the circuit; once open, further calls must fail
 * immediately with {@link CallNotPermittedException} rather than attempting the
 * simulated gateway logic (and therefore never reaching the point where they'd throw
 * {@link PaymentGatewayUnavailableException} instead).
 */
@SpringBootTest
class PaymentGatewayCircuitBreakerTest {

    @Autowired
    private PaymentGatewayClient paymentGatewayClient;

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    private CircuitBreaker circuitBreaker;

    @BeforeEach
    void resetCircuit() {
        circuitBreaker = circuitBreakerRegistry.circuitBreaker("paymentGateway");
        circuitBreaker.reset();
    }

    @Test
    void repeatedGatewayFailuresOpenTheCircuitThenFurtherCallsFailFast() {
        assertThat(circuitBreaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);

        for (int i = 0; i < 5; i++) {
            Throwable failure = attemptCharge(9000L + i, PaymentGatewayClient.FORCED_FAILURE_SENTINEL);
            assertThat(unwrap(failure))
                    .as("call %d should fail with the simulated gateway outage, not a circuit rejection", i)
                    .isInstanceOf(PaymentGatewayUnavailableException.class);
        }

        assertThat(circuitBreaker.getState())
                .as("5/5 failures against minimum-number-of-calls=5, failure-rate-threshold=50%% must open the circuit")
                .isEqualTo(CircuitBreaker.State.OPEN);

        // A perfectly normal, approvable amount — proves the circuit rejects the call
        // before the gateway logic (which would have approved this) ever runs.
        Throwable rejectedWhileOpen = attemptCharge(9999L, new BigDecimal("42.00"));
        assertThat(unwrap(rejectedWhileOpen))
                .as("once open, calls must fail fast via the circuit breaker, not reach the gateway logic")
                .isInstanceOf(CallNotPermittedException.class);
    }

    private Throwable attemptCharge(long orderId, BigDecimal amount) {
        try {
            paymentGatewayClient.charge(orderId, amount).get(5, TimeUnit.SECONDS);
            return null;
        } catch (Throwable t) {
            return t;
        }
    }

    private static Throwable unwrap(Throwable t) {
        return t.getCause() != null ? t.getCause() : t;
    }
}
