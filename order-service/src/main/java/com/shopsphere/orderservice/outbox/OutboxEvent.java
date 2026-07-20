package com.shopsphere.orderservice.outbox;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * The transactional-outbox row: written in the <em>same local transaction</em> as the
 * {@code Order} it describes (see {@code OrderService.createOrder}), so there is never
 * a moment where the order exists in Postgres but its "order created" event doesn't
 * exist anywhere — no dual-write between Postgres and Kafka. {@link OutboxPoller}
 * publishes these to Kafka afterward, on its own schedule, and marks them processed.
 */
@Entity
@Table(name = "outbox_event")
public class OutboxEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "aggregate_id", nullable = false)
    private Long aggregateId;

    @Column(name = "event_type", nullable = false)
    private String eventType;

    /** Which Kafka topic this row publishes to — {@code order-events}, {@code shipment-requests}, etc. */
    @Column(nullable = false)
    private String topic;

    /** The Kafka message key — {@code customerId}, so every event for one customer lands on the same partition. */
    @Column(name = "partition_key", nullable = false)
    private String partitionKey;

    @Column(nullable = false, columnDefinition = "text")
    private String payload;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "processed_at")
    private Instant processedAt;

    protected OutboxEvent() {
        // JPA
    }

    public OutboxEvent(Long aggregateId, String eventType, String topic, String partitionKey, String payload) {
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
