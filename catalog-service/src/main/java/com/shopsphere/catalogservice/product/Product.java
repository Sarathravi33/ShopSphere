package com.shopsphere.catalogservice.product;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * A catalog product. Schema is owned by
 * {@code db/migration/V1__init_catalog_schema.sql} (see
 * docs/adr/0005-flyway-over-hibernate-ddl-auto.md) — this mapping must match that
 * schema exactly, since {@code ddl-auto: validate} will fail startup otherwise rather
 * than silently altering the table.
 */
@Entity
@Table(name = "products")
public class Product {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String sku;

    @Column(nullable = false)
    private String name;

    private String description;

    @Column(nullable = false)
    private String category;

    @Column(nullable = false)
    private BigDecimal price;

    @Column(name = "stock_quantity", nullable = false)
    private int stockQuantity;

    @Column(nullable = false)
    private boolean active;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /** No-arg constructor required by JPA for proxying/reflection — never call directly. */
    protected Product() {
        // JPA
    }

    /**
     * Creates a new product. {@code createdAt} is stamped at construction time, not
     * left to the database — keeps the value deterministic and testable without
     * depending on the database's clock.
     */
    public Product(String sku, String name, String description, String category,
                    BigDecimal price, int stockQuantity, boolean active) {
        this.sku = sku;
        this.name = name;
        this.description = description;
        this.category = category;
        this.price = price;
        this.stockQuantity = stockQuantity;
        this.active = active;
        this.createdAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public String getSku() {
        return sku;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public String getCategory() {
        return category;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public int getStockQuantity() {
        return stockQuantity;
    }

    public boolean isActive() {
        return active;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    /** Derived, not persisted: {@code true} when {@link #stockQuantity} &gt; 0. */
    public boolean isInStock() {
        return stockQuantity > 0;
    }
}
