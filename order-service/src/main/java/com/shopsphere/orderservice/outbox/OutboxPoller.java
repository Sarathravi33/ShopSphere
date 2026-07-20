package com.shopsphere.orderservice.outbox;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Publishes {@link OutboxEvent} rows to Kafka on a schedule, independent of whatever
 * transaction originally wrote them. Send failures leave a row unprocessed for the
 * next poll — never marked processed until the send genuinely succeeds — so a
 * transient Kafka outage delays delivery rather than losing the event.
 *
 * <p>Each row carries its own {@link OutboxEvent#getTopic()} — this outbox serves more
 * than one topic since Phase 7 ({@code order-events} for {@code ORDER_COMPLETED},
 * {@code shipment-requests} for {@code SHIPMENT_REQUESTED}), so the poller routes per
 * row rather than assuming a single destination. Keyed by
 * {@link OutboxEvent#getPartitionKey()} ({@code customerId}) — this is what makes
 * every event for one customer land on the same partition and preserve order between
 * them. See {@code OrderEventPartitioningTest} and
 * docs/adr/0015-transactional-outbox-and-producer-config.md.
 */
@Component
public class OutboxPoller {

    private static final Logger log = LoggerFactory.getLogger(OutboxPoller.class);

    private final OutboxEventRepository outboxEventRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;

    public OutboxPoller(OutboxEventRepository outboxEventRepository, KafkaTemplate<String, String> kafkaTemplate) {
        this.outboxEventRepository = outboxEventRepository;
        this.kafkaTemplate = kafkaTemplate;
    }

    @Scheduled(fixedDelayString = "${order.outbox.poll-interval-ms:1000}")
    public void publishPendingEvents() {
        List<OutboxEvent> pending = outboxEventRepository.findUnprocessed();
        for (OutboxEvent event : pending) {
            publishOne(event);
        }
    }

    private void publishOne(OutboxEvent event) {
        try {
            // .get() makes this poll iteration wait for the broker's ack before
            // moving on — acceptable here since the poller runs on its own schedule,
            // not on a request thread; blocking briefly costs nothing a caller notices.
            kafkaTemplate.send(event.getTopic(), event.getPartitionKey(), event.getPayload()).get();
            markProcessed(event.getId());
        } catch (Exception publishFailure) {
            log.warn("Failed to publish outbox event {} — will retry next poll", event.getId(), publishFailure);
        }
    }

    @Transactional
    void markProcessed(Long eventId) {
        outboxEventRepository.findById(eventId).ifPresent(event -> {
            event.markProcessed();
            outboxEventRepository.save(event);
        });
    }
}
