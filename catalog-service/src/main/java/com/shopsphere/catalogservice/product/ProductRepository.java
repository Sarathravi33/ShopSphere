package com.shopsphere.catalogservice.product;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

/**
 * Product persistence. Combines three distinct query mechanisms on purpose, each
 * demonstrating a different technique:
 * <ul>
 *   <li>{@link JpaRepository} — plain CRUD ({@code save}, {@code findById}, ...) used
 *       for simple lookups/creation.</li>
 *   <li>{@link #findBySkuIgnoreCase} — an explicit hand-written {@code @Query} (JPQL),
 *       for a fixed, known query shape.</li>
 *   <li>{@link ProductRepositoryCustom} (implemented by {@link ProductRepositoryImpl})
 *       — a hand-rolled {@code CriteriaBuilder} query, for the dynamic faceted-search
 *       + keyset-pagination case that neither of the above fits well.</li>
 * </ul>
 * {@link JpaSpecificationExecutor} is kept available for any future ad-hoc
 * Specification lookup that doesn't need keyset pagination.
 */
public interface ProductRepository
        extends JpaRepository<Product, Long>, JpaSpecificationExecutor<Product>, ProductRepositoryCustom {

    /**
     * Case-insensitive exact SKU lookup, backed by a real {@code @Query} rather than a
     * derived method name — the concrete example of the "Custom Queries" concept,
     * distinct from the dynamic Specification-based search in {@link ProductRepositoryCustom}.
     *
     * @param sku the SKU to match, case-insensitively
     * @return the matching product, if any
     */
    @Query("SELECT p FROM Product p WHERE LOWER(p.sku) = LOWER(:sku)")
    Optional<Product> findBySkuIgnoreCase(@Param("sku") String sku);
}
