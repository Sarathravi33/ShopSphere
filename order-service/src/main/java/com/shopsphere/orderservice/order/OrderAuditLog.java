package com.shopsphere.orderservice.order;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * Written via {@link OrderAuditService#record} in a {@code REQUIRES_NEW} transaction —
 * deliberately independent of the main order transaction, so an audit trail entry
 * survives even when the order write it's describing gets rolled back. See
 * {@code OrderAuditServiceTest} and docs/adr's Phase 5 write-up.
 */
@Entity
@Table(name = "order_audit_log")
public class OrderAuditLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_id", nullable = false)
    private Long orderId;

    @Column(name = "event_type", nullable = false)
    private String eventType;

    @Column(nullable = false)
    private String details;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected OrderAuditLog() {
        // JPA
    }

    public OrderAuditLog(Long orderId, String eventType, String details) {
        this.orderId = orderId;
        this.eventType = eventType;
        this.details = details;
        this.createdAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public Long getOrderId() {
        return orderId;
    }

    public String getEventType() {
        return eventType;
    }

    public String getDetails() {
        return details;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
