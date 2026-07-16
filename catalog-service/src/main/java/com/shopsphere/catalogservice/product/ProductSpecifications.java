package com.shopsphere.catalogservice.product;

import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;

/**
 * Composable filter predicates for the faceted product search. Each factory method
 * returns {@code null} when its filter isn't supplied — {@link Specification#where}
 * treats a null Specification as "no restriction," which is what lets
 * {@link #fromCriteria} chain all four filters together regardless of which are
 * actually present in a given request.
 */
public final class ProductSpecifications {

    private ProductSpecifications() {
    }

    /** @return an exact-category predicate, or {@code null} if {@code category} is blank/absent. */
    public static Specification<Product> hasCategory(String category) {
        if (category == null || category.isBlank()) {
            return null;
        }
        return (root, query, cb) -> cb.equal(root.get("category"), category);
    }

    /**
     * @return a price-range predicate covering whichever of {@code minPrice}/
     *         {@code maxPrice} are supplied (between/greater-or-equal/less-or-equal
     *         as appropriate), or {@code null} if neither bound is given.
     */
    public static Specification<Product> priceBetween(BigDecimal minPrice, BigDecimal maxPrice) {
        if (minPrice == null && maxPrice == null) {
            return null;
        }
        return (root, query, cb) -> {
            if (minPrice != null && maxPrice != null) {
                return cb.between(root.get("price"), minPrice, maxPrice);
            }
            if (minPrice != null) {
                return cb.greaterThanOrEqualTo(root.get("price"), minPrice);
            }
            return cb.lessThanOrEqualTo(root.get("price"), maxPrice);
        };
    }

    /** @return a "stock &gt; 0" predicate when {@code inStock} is {@code true}; {@code null} (no restriction) otherwise. */
    public static Specification<Product> inStock(Boolean inStock) {
        if (inStock == null || !inStock) {
            return null;
        }
        return (root, query, cb) -> cb.greaterThan(root.get("stockQuantity"), 0);
    }

    /** Always applied by {@link #fromCriteria} — search never surfaces deactivated products. */
    public static Specification<Product> isActive() {
        return (root, query, cb) -> cb.isTrue(root.get("active"));
    }

    /** Combines all facets from {@code criteria} into one Specification, ANDed together. */
    public static Specification<Product> fromCriteria(ProductSearchCriteria criteria) {
        return Specification.where(isActive())
                .and(hasCategory(criteria.category()))
                .and(priceBetween(criteria.minPrice(), criteria.maxPrice()))
                .and(inStock(criteria.inStock()));
    }
}
