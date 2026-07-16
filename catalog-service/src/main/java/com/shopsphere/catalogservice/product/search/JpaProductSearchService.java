package com.shopsphere.catalogservice.product.search;

import com.shopsphere.catalogservice.product.Product;
import com.shopsphere.catalogservice.product.ProductRepository;
import com.shopsphere.catalogservice.product.ProductSearchCriteria;
import com.shopsphere.catalogservice.product.dto.KeysetPage;
import com.shopsphere.catalogservice.product.dto.ProductResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * The real, working search backend — Postgres via {@link ProductRepository}'s
 * keyset query. Active whenever {@code catalog.search.engine} is "jpa" or unset.
 */
@Service
@ConditionalOnProperty(name = "catalog.search.engine", havingValue = "jpa", matchIfMissing = true)
public class JpaProductSearchService implements ProductSearchService {

    private final ProductRepository productRepository;

    public JpaProductSearchService(ProductRepository productRepository) {
        this.productRepository = productRepository;
    }

    /**
     * {@inheritDoc}
     *
     * <p>Fetches {@code size + 1} rows from {@link ProductRepository#searchKeyset} —
     * if that extra row comes back, there's more beyond this page ({@code hasMore =
     * true}), and it's trimmed off before mapping to the response. This is the whole
     * "derive hasMore without a COUNT query" trick in one place.
     */
    @Override
    @Transactional(readOnly = true)
    public KeysetPage<ProductResponse> search(ProductSearchCriteria criteria, Long cursor, int size) {
        List<Product> rows = productRepository.searchKeyset(criteria, cursor, size + 1);

        boolean hasMore = rows.size() > size;
        List<Product> page = hasMore ? rows.subList(0, size) : rows;

        Long nextCursor = hasMore ? page.get(page.size() - 1).getId() : null;
        List<ProductResponse> items = page.stream().map(ProductResponse::from).toList();

        return new KeysetPage<>(items, nextCursor, hasMore);
    }
}
