package com.shopsphere.orderservice.order;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface OrderRepository extends JpaRepository<Order, Long> {

    /**
     * Fetch-joins {@code items} in the same query — see docs/adr/0007's N+1 fix. Every
     * read path that needs an order's line items (currently just
     * {@code OrderController.getById}) must use this, never the inherited
     * {@code findById}, since {@code open-in-view: false} means a plain
     * {@code findById} followed by touching {@code items} outside a transaction throws
     * {@code LazyInitializationException} rather than silently issuing a second query.
     */
    @EntityGraph(attributePaths = "items")
    Optional<Order> findWithItemsById(Long id);
}
