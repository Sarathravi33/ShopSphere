package com.shopsphere.bulkimportservice.ingest;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * A bulk-uploaded row staged for whatever downstream process applies it to the real
 * catalog — batch-service's Phase 10 bulk price-update job is the intended consumer.
 * Deliberately not the same table as catalog-service's {@code products} — bulk-import
 * owns its own database (true microservice isolation, same convention as every other
 * service in this project).
 */
@Entity
@Table(name = "staged_product_row")
public class StagedProductRow {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 64)
    private String sku;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false, length = 64)
    private String category;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal price;

    @Column(name = "stock_quantity", nullable = false)
    private int stockQuantity;

    @Column(name = "source_file", nullable = false)
    private String sourceFile;

    @Column(name = "imported_at", nullable = false)
    private Instant importedAt;

    protected StagedProductRow() {
    }

    public StagedProductRow(String sku, String name, String category, BigDecimal price, int stockQuantity, String sourceFile) {
        this.sku = sku;
        this.name = name;
        this.category = category;
        this.price = price;
        this.stockQuantity = stockQuantity;
        this.sourceFile = sourceFile;
        this.importedAt = Instant.now();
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

    public String getCategory() {
        return category;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public int getStockQuantity() {
        return stockQuantity;
    }

    public String getSourceFile() {
        return sourceFile;
    }

    public Instant getImportedAt() {
        return importedAt;
    }
}
