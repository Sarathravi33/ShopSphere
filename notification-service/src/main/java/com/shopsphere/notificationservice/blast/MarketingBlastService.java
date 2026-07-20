package com.shopsphere.notificationservice.blast;

import com.shopsphere.notificationservice.notification.NotificationSenderClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;

/**
 * The high-fan-out counterpart to {@link com.shopsphere.notificationservice.notification.NotificationService}'s
 * {@code @Async} low-priority path: a marketing blast to potentially tens of
 * thousands of subscribers, run against either a bounded platform-thread pool or a
 * virtual-thread-per-task executor, so the two can be benchmarked against each other
 * on this project's actual I/O-bound simulated workload rather than taken on faith.
 * See docs/adr/0022 for the measured numbers.
 */
@Service
public class MarketingBlastService {

    private final NotificationSenderClient senderClient;
    private final int defaultPlatformPoolSize;

    public MarketingBlastService(
            NotificationSenderClient senderClient,
            @Value("${notification.blast.default-platform-pool-size:200}") int defaultPlatformPoolSize
    ) {
        this.senderClient = senderClient;
        this.defaultPlatformPoolSize = defaultPlatformPoolSize;
    }

    public BlastResult runWithVirtualThreads(int subscriberCount) {
        return run(subscriberCount, Executors.newVirtualThreadPerTaskExecutor(), "VIRTUAL");
    }

    public BlastResult runWithPlatformThreadPool(int subscriberCount) {
        return run(subscriberCount, Executors.newFixedThreadPool(defaultPlatformPoolSize), "PLATFORM");
    }

    private BlastResult run(int subscriberCount, ExecutorService executor, String executorType) {
        long start = System.nanoTime();
        try (executor) {
            List<CompletableFuture<Void>> sends = IntStream.range(0, subscriberCount)
                    .mapToObj(i -> CompletableFuture.runAsync(
                            () -> senderClient.send("subscriber-" + i, "Big sale, today only!"), executor))
                    .toList();
            CompletableFuture.allOf(sends.toArray(new CompletableFuture[0])).join();
        }
        long elapsedMillis = (System.nanoTime() - start) / 1_000_000;
        return new BlastResult(subscriberCount, executorType, elapsedMillis);
    }
}
