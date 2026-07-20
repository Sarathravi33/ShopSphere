package com.shopsphere.notificationservice.blast;

import com.shopsphere.notificationservice.notification.NotificationSenderClient;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pure unit test, no Spring context — {@link MarketingBlastService} only depends on
 * {@link NotificationSenderClient}, constructed directly with a real simulated I/O
 * latency. Proves, with real measured numbers (not a guess), that a
 * virtual-thread-per-task executor dramatically outperforms a bounded platform-thread
 * pool on this I/O-bound (blocking-sleep-per-task) workload — see docs/adr/0022 for
 * the actual numbers this test produced, transcribed from a real run.
 */
class MarketingBlastBenchmarkTest {

    private static final Logger log = LoggerFactory.getLogger(MarketingBlastBenchmarkTest.class);

    @Test
    void virtualThreadsOutperformABoundedPlatformPoolForHighFanOutIo() {
        NotificationSenderClient senderClient = new NotificationSenderClient(50);
        MarketingBlastService blastService = new MarketingBlastService(senderClient, 200);
        int subscriberCount = 5000;

        BlastResult platformResult = blastService.runWithPlatformThreadPool(subscriberCount);
        BlastResult virtualResult = blastService.runWithVirtualThreads(subscriberCount);

        log.info("BENCHMARK RESULT — subscribers={} platform={}ms virtual={}ms",
                subscriberCount, platformResult.elapsedMillis(), virtualResult.elapsedMillis());

        assertThat(virtualResult.elapsedMillis())
                .as("virtual threads should complete far faster than the bounded platform pool for this fan-out")
                .isLessThan(platformResult.elapsedMillis());
        assertThat(virtualResult.elapsedMillis())
                .as("virtual threads shouldn't scale with subscriberCount/poolSize the way the bounded pool does — roughly one simulated-latency window")
                .isLessThan(1000);
        assertThat(platformResult.elapsedMillis())
                .as("the bounded 200-thread pool must take multiple batches of the 50ms simulated latency for 5000 tasks")
                .isGreaterThan(1000);
    }
}
