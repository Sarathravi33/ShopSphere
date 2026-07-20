package com.shopsphere.notificationservice.notification;

import com.shopsphere.notificationservice.kafka.OrderCompletedEvent;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.time.Instant;

/**
 * The idempotent-send core {@link com.shopsphere.notificationservice.kafka.OrderEventNotificationListener}
 * gates its manual ack on — see docs/adr/0021. Safe to call more than once with the
 * same order: a redelivery (after a crash before the original ack) sends nothing the
 * second time, proven by {@code NotificationServiceIdempotencyTest}.
 */
@Service
public class NotificationService {

    private final NotificationSenderClient senderClient;
    private final NotificationIdempotencyStore idempotencyStore;
    private final SentNotificationLog sentNotificationLog;

    public NotificationService(
            NotificationSenderClient senderClient,
            NotificationIdempotencyStore idempotencyStore,
            SentNotificationLog sentNotificationLog
    ) {
        this.senderClient = senderClient;
        this.idempotencyStore = idempotencyStore;
        this.sentNotificationLog = sentNotificationLog;
    }

    /**
     * Sends the customer-facing order-confirmation notification — synchronous and
     * idempotent, deliberately, since {@link com.shopsphere.notificationservice.kafka.OrderEventNotificationListener}
     * must know the send genuinely succeeded before it acknowledges the Kafka message.
     *
     * @return {@code true} if this call actually sent a notification; {@code false}
     *         if {@code event.orderId()} was already sent (a duplicate/redelivery)
     */
    public boolean notifyOrderCompleted(OrderCompletedEvent event) {
        if (!idempotencyStore.markSentIfAbsent(event.orderId())) {
            return false;
        }
        senderClient.send(event.customerId(), "Your order " + event.orderId() + " is complete!");
        sentNotificationLog.record(new SentNotification(event.orderId(), event.customerId(), "EMAIL", Instant.now()));
        return true;
    }

    /**
     * A best-effort, low-priority side notification (an internal ops channel ping) —
     * deliberately outside the idempotency/ack-gating guarantee above: fire-and-forget
     * via {@code @Async}, since losing or duplicating this one costs nothing, unlike
     * the customer-facing send. Uses Spring Boot's default async executor (no custom
     * pool configured) — intentional, since this path's whole point is "don't care,
     * don't block," in contrast with the deliberately-configured virtual-thread
     * executor used for the high-fan-out marketing case (docs/adr/0022).
     */
    @Async
    public void notifyOpsChannelAsync(OrderCompletedEvent event) {
        senderClient.send("ops-channel", "Order " + event.orderId() + " completed for " + event.customerId());
    }
}
