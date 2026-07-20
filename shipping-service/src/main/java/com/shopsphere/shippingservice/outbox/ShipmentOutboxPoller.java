package com.shopsphere.shippingservice.outbox;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Publishes {@link ShipmentOutboxEvent} rows to Kafka on a schedule — the same
 * transactional-outbox poller pattern as order-service's {@code OutboxPoller}, applied
 * here for shipping-service's own {@code shipment-events} publications.
 */
@Component
public class ShipmentOutboxPoller {

    private static final Logger log = LoggerFactory.getLogger(ShipmentOutboxPoller.class);

    private final ShipmentOutboxEventRepository outboxEventRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;

    public ShipmentOutboxPoller(ShipmentOutboxEventRepository outboxEventRepository, KafkaTemplate<String, String> kafkaTemplate) {
        this.outboxEventRepository = outboxEventRepository;
        this.kafkaTemplate = kafkaTemplate;
    }

    @Scheduled(fixedDelayString = "${shipping.outbox.poll-interval-ms:1000}")
    public void publishPendingEvents() {
        List<ShipmentOutboxEvent> pending = outboxEventRepository.findUnprocessed();
        for (ShipmentOutboxEvent event : pending) {
            publishOne(event);
        }
    }

    private void publishOne(ShipmentOutboxEvent event) {
        try {
            kafkaTemplate.send(event.getTopic(), event.getPartitionKey(), event.getPayload()).get();
            markProcessed(event.getId());
        } catch (Exception publishFailure) {
            log.warn("Failed to publish shipment outbox event {} — will retry next poll", event.getId(), publishFailure);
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
