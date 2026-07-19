package com.shopsphere.orderservice.checkout;

import com.shopsphere.orderservice.saga.OrderSagaOrchestrator;
import com.shopsphere.orderservice.saga.SagaFailedException;
import com.shopsphere.orderservice.saga.dto.CheckoutRequest;
import com.shopsphere.orderservice.saga.dto.CheckoutResult;
import org.springframework.stereotype.Service;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * The controller-facing entry point to the checkout Saga — submits every request
 * through {@link CheckoutExecutorConfig}'s bounded {@link ThreadPoolExecutor} instead
 * of running the Saga on the request thread directly, so a burst of concurrent
 * checkouts is throttled by the pool rather than each one independently hammering
 * inventory-service and pricing-service.
 */
@Service
public class CheckoutFanOutService {

    private static final long RESULT_TIMEOUT_SECONDS = 30;

    private final ThreadPoolExecutor checkoutExecutor;
    private final OrderSagaOrchestrator orchestrator;

    public CheckoutFanOutService(ThreadPoolExecutor checkoutExecutor, OrderSagaOrchestrator orchestrator) {
        this.checkoutExecutor = checkoutExecutor;
        this.orchestrator = orchestrator;
    }

    /**
     * Runs the checkout Saga for this request through the bounded pool and blocks for
     * its result. Under {@code CallerRunsPolicy}, that submission — and therefore this
     * whole call — may itself execute the Saga synchronously on the caller's thread
     * when the pool and its queue are both saturated.
     *
     * @throws SagaFailedException if the Saga ran and failed (see its own Javadoc)
     * @throws IllegalStateException if the result couldn't be obtained at all
     *                                (interrupted, or timed out waiting)
     */
    public CheckoutResult submit(CheckoutRequest request) {
        Future<CheckoutResult> future = checkoutExecutor.submit(() -> orchestrator.checkout(request));
        try {
            return future.get(RESULT_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof RuntimeException runtimeCause) {
                throw runtimeCause;
            }
            throw new IllegalStateException("Checkout failed unexpectedly", e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for checkout to complete", e);
        } catch (TimeoutException e) {
            throw new IllegalStateException("Checkout timed out after " + RESULT_TIMEOUT_SECONDS + "s", e);
        }
    }
}
