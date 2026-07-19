package com.shopsphere.orderservice.checkout;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A fixed-size, bounded-queue thread pool that every checkout request is submitted
 * through — see {@link CheckoutFanOutService}. Sized deliberately small
 * (core = max = 4, queue = 8): once 12 checkouts are already in flight or queued, the
 * 13th runs {@link ThreadPoolExecutor.CallerRunsPolicy} instead of a new one being
 * spun up or the request being silently dropped — this is what protects
 * inventory-service and pricing-service from a thundering herd during a checkout
 * burst, at the cost of the calling (Tomcat request) thread doing the work itself and
 * slowing incoming request acceptance. See docs/adr/0016-checkout-executor-policy.md.
 */
@Configuration
public class CheckoutExecutorConfig {

    @Bean(destroyMethod = "shutdown")
    public ThreadPoolExecutor checkoutExecutor(
            @Value("${order.checkout.fan-out.core-pool-size:4}") int corePoolSize,
            @Value("${order.checkout.fan-out.max-pool-size:4}") int maxPoolSize,
            @Value("${order.checkout.fan-out.queue-capacity:8}") int queueCapacity
    ) {
        return new ThreadPoolExecutor(
                corePoolSize,
                maxPoolSize,
                60L, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(queueCapacity),
                namedThreadFactory(),
                new ThreadPoolExecutor.CallerRunsPolicy()
        );
    }

    private ThreadFactory namedThreadFactory() {
        AtomicInteger counter = new AtomicInteger(1);
        return runnable -> {
            Thread thread = new Thread(runnable, "checkout-fanout-" + counter.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        };
    }
}
