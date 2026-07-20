package com.shopsphere.notificationservice.kafka;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shopsphere.notificationservice.notification.NotificationService;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

/**
 * Consumes {@code order-events} independently of order-service's own knowledge that
 * this consumer exists — pure choreography (docs/adr/0023), the opposite style from
 * order-service's Saga orchestration (docs/adr/0014). Runs 3 instances in the same
 * consumer group (docs/adr/0020) with cooperative-sticky rebalancing, {@code
 * concurrency} matching {@code order-events}' partition count.
 *
 * <p>{@code AckMode.MANUAL_IMMEDIATE} (configured on the listener container, not
 * here) means the offset is committed only when {@link Acknowledgment#acknowledge()}
 * is called below — after the customer-facing notification has genuinely been sent,
 * not on message receipt. If this process crashes between the send and the ack,
 * Kafka redelivers the same message to whichever consumer picks up that partition;
 * {@link NotificationService#notifyOrderCompleted}'s idempotency check is what
 * prevents that redelivery from sending a second notification. See docs/adr/0021.
 */
@Component
public class OrderEventNotificationListener {

    private final NotificationService notificationService;
    private final ObjectMapper objectMapper;

    public OrderEventNotificationListener(NotificationService notificationService, ObjectMapper objectMapper) {
        this.notificationService = notificationService;
        this.objectMapper = objectMapper;
    }

    @KafkaListener(
            topics = "${notification.kafka.order-events-topic:order-events}",
            groupId = "${spring.kafka.consumer.group-id}",
            concurrency = "${notification.kafka.listener.concurrency:6}",
            containerFactory = "orderEventListenerContainerFactory"
    )
    public void onOrderEvent(String payload, Acknowledgment acknowledgment) throws Exception {
        // order-events carries more than one event type (ORDER_COMPLETED, and later
        // phases' own); only ORDER_COMPLETED payloads parse into OrderCompletedEvent
        // (they share no discriminator field in this project's outbox shape), so
        // anything else is treated as not-for-us and simply acknowledged.
        if (!looksLikeOrderCompletedEvent(payload)) {
            acknowledgment.acknowledge();
            return;
        }

        OrderCompletedEvent event = objectMapper.readValue(payload, OrderCompletedEvent.class);
        notificationService.notifyOrderCompleted(event);
        notificationService.notifyOpsChannelAsync(event);
        acknowledgment.acknowledge();
    }

    private boolean looksLikeOrderCompletedEvent(String payload) {
        return payload.contains("\"orderId\"") && payload.contains("\"totalAmount\"") && payload.contains("\"completedAt\"");
    }
}
