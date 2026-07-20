package com.shopsphere.notificationservice.notification;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Stands in for a real email/SMS provider — out of scope for this exercise, whose
 * point is the consumer-group/idempotency/fan-out mechanics around the call, not a
 * third-party integration's API. The simulated latency is real enough to make the
 * platform-thread-pool vs virtual-thread comparison (docs/adr/0022) meaningful — an
 * instant no-op send wouldn't expose any difference between the two.
 */
@Component
public class NotificationSenderClient {

    private final long simulatedLatencyMillis;

    public NotificationSenderClient(@Value("${notification.sender.simulated-latency-ms:50}") long simulatedLatencyMillis) {
        this.simulatedLatencyMillis = simulatedLatencyMillis;
    }

    /** Simulates sending one notification — always "succeeds", after the simulated I/O delay. */
    public void send(String recipient, String message) {
        sleepQuietly(simulatedLatencyMillis);
    }

    private static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
