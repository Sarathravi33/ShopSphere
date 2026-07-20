package com.shopsphere.shippingservice.outbox;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * The transactional-outbox row for shipping-service's own events — written in the same
 * local transaction as the {@link com.shopsphere.shippingservice.shipment.Shipment}
 * row it describes, same pattern and same reasoning as order-service's
 * {@code OutboxEvent} (docs/adr/0015): never a moment where a shipment is persisted but
 * nothing durably records that its event needs publishing.
 */
@Entity
@Table(name = "shipment_outbox_event")
public class ShipmentOutboxEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "aggregate_id", nullable = false)
    private Long aggregateId;

    @Column(name = "event_type", nullable = false)
    private String eventType;

    @Column(nullable = false)
    private String topic;

    /** The Kafka message key — {@code customerId}, same partitioning rationale as order-service's outbox. */
    @Column(name = "partition_key", nullable = false)
    private String partitionKey;

    @Column(nullable = false, columnDefinition = "text")
    private String payload;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "processed_at")
    private Instant processedAt;

    protected ShipmentOutboxEvent() {
        // JPA
    }

    public ShipmentOutboxEvent(Long aggregateId, String eventType, String topic, String partitionKey, String payload) {
        this.aggregateId = aggregateId;
        this.eventType = eventType;
        this.topic = topic;
        this.partitionKey = partitionKey;
        this.payload = payload;
        this.createdAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public Long getAggregateId() {
        return aggregateId;
    }

    public String getEventType() {
        return eventType;
    }

    public String getTopic() {
        return topic;
    }

    public String getPartitionKey() {
        return partitionKey;
    }

    public String getPayload() {
        return payload;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getProcessedAt() {
        return processedAt;
    }

    public void markProcessed() {
        this.processedAt = Instant.now();
    }
}
