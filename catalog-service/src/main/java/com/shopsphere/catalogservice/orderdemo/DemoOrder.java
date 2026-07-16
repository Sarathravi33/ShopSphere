package com.shopsphere.catalogservice.orderdemo;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "demo_orders")
public class DemoOrder {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "customer_id", nullable = false)
    private String customerId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    // Default fetch type for @OneToMany is already LAZY — left implicit here on
    // purpose, since the point of this entity is to demonstrate what happens when you
    // *don't* also fetch-join the nested association (see DemoOrderItem.product).
    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<DemoOrderItem> items = new ArrayList<>();

    protected DemoOrder() {
        // JPA
    }

    public DemoOrder(String customerId) {
        this.customerId = customerId;
        this.createdAt = Instant.now();
    }

    public void addItem(DemoOrderItem item) {
        items.add(item);
        item.setOrder(this);
    }

    public Long getId() {
        return id;
    }

    public String getCustomerId() {
        return customerId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public List<DemoOrderItem> getItems() {
        return items;
    }
}
