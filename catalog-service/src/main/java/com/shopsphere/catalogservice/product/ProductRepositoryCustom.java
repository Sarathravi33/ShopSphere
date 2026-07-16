package com.shopsphere.catalogservice.product;

import java.util.List;

public interface ProductRepositoryCustom {

    /**
     * Keyset (seek) pagination: returns up to {@code limit} products with
     * {@code id > cursorId} (or from the start, if {@code cursorId} is null), ordered
     * by id ascending. Deliberately hand-built with the CriteriaBuilder instead of a
     * Specification-executor {@code Page<>} return type — Spring Data always issues a
     * COUNT query alongside the content query when returning a Page, which is exactly
     * the cost keyset pagination exists to avoid at scale. See
     * docs/adr/0006-keyset-vs-offset-pagination.md.
     */
    List<Product> searchKeyset(ProductSearchCriteria criteria, Long cursorId, int limit);
}
