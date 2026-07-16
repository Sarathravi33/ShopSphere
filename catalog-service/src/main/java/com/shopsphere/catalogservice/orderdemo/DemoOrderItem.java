package com.shopsphere.catalogservice.orderdemo;

import com.shopsphere.catalogservice.product.Product;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;

@Entity
@Table(name = "demo_order_items")
public class DemoOrderItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // JPA defaults @ManyToOne to FetchType.EAGER — explicitly overridden to LAZY on
    // both associations below. This is the crux of the N+1 exercise: even though the
    // *collection* (DemoOrder.items) is lazy by default, each item's *own* Product
    // association would still be fetched eagerly (one query per item, automatically)
    // if this override weren't here — arguably worse, because it wouldn't even show up
    // as a distinct "lazy load" in a stack trace, just N extra queries Hibernate issues
    // silently while materializing the collection.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id", nullable = false)
    private DemoOrder order;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @Column(nullable = false)
    private int quantity;

    @Column(name = "price_at_purchase", nullable = false)
    private BigDecimal priceAtPurchase;

    protected DemoOrderItem() {
        // JPA
    }

    public DemoOrderItem(Product product, int quantity, BigDecimal priceAtPurchase) {
        this.product = product;
        this.quantity = quantity;
        this.priceAtPurchase = priceAtPurchase;
    }

    void setOrder(DemoOrder order) {
        this.order = order;
    }

    public Long getId() {
        return id;
    }

    public DemoOrder getOrder() {
        return order;
    }

    public Product getProduct() {
        return product;
    }

    public int getQuantity() {
        return quantity;
    }

    public BigDecimal getPriceAtPurchase() {
        return priceAtPurchase;
    }
}
