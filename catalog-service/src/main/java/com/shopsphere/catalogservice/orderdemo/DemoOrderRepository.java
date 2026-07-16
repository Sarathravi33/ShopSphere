package com.shopsphere.catalogservice.orderdemo;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

/**
 * Two load paths for the same aggregate, deliberately: {@link #findById} (inherited
 * from {@link JpaRepository}) for the naive/N+1 path, and
 * {@link #findByIdWithItemsAndProducts} for the fixed one. See
 * docs/adr/0007-n-plus-one-fix.md.
 */
public interface DemoOrderRepository extends JpaRepository<DemoOrder, Long> {

    // Naive path: inherited findById(id) — items and each item's product all stay
    // lazy. Fine on its own; the N+1 shows up only once the caller actually touches
    // item.getProduct() for every item, which OrderDemoService.getOrderNaive does on
    // purpose to reproduce it.

    /**
     * Loads a demo order with its items and each item's product already fetched in
     * one query — {@code @EntityGraph} tells Hibernate to join both associations in
     * with the order itself (compiled to SQL joins), instead of leaving them lazy.
     *
     * @param id the demo order's id
     * @return the order with items/products fully materialized, if found
     */
    @EntityGraph(attributePaths = {"items", "items.product"})
    @Query("SELECT o FROM DemoOrder o WHERE o.id = :id")
    Optional<DemoOrder> findByIdWithItemsAndProducts(@Param("id") Long id);
}
