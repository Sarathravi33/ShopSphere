package com.shopsphere.catalogservice.product;

import java.math.BigDecimal;

/**
 * The faceted-search filters, independent of pagination (cursor/size live alongside
 * this, not inside it — see {@link ProductRepositoryCustom#searchKeyset}). Every field
 * is nullable/optional; {@link ProductSpecifications#fromCriteria} treats an absent
 * field as "no restriction on that facet," not "match nothing."
 *
 * @param category exact-match category facet, or {@code null} for any category
 * @param minPrice inclusive lower price bound, or {@code null} for no lower bound
 * @param maxPrice inclusive upper price bound, or {@code null} for no upper bound
 * @param inStock  {@code true} to restrict to in-stock products; {@code null}/{@code false} applies no stock filter
 */
public record ProductSearchCriteria(String category, BigDecimal minPrice, BigDecimal maxPrice, Boolean inStock) {
}
