package com.shopsphere.inventoryservice.inventory;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;

/**
 * The authoritative stock count for one SKU. Schema owned by
 * {@code db/migration/V1__init_inventory_schema.sql} (same {@code ddl-auto: validate}
 * convention as catalog-service — see docs/adr/0005 in that service).
 *
 * <p>{@link #version} backs JPA optimistic locking ({@code @Version}) — present on
 * every row, but only actually enforced by {@link InventoryService}'s optimistic
 * decrement path. The <em>shipped</em> decrement path uses a pessimistic row lock
 * instead; see docs/adr/0009-inventory-concurrency-control.md for why.
 */
@Entity
@Table(name = "inventory_items")
public class InventoryItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String sku;

    @Column(name = "available_quantity", nullable = false)
    private int availableQuantity;

    @Version
    @Column(nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /** No-arg constructor required by JPA — never call directly. */
    protected InventoryItem() {
        // JPA
    }

    public InventoryItem(String sku, int availableQuantity) {
        this.sku = sku;
        this.availableQuantity = availableQuantity;
        this.createdAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public String getSku() {
        return sku;
    }

    public int getAvailableQuantity() {
        return availableQuantity;
    }

    public void setAvailableQuantity(int availableQuantity) {
        this.availableQuantity = availableQuantity;
    }

    public long getVersion() {
        return version;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
