package com.shopsphere.catalogservice.product.search;

import com.shopsphere.catalogservice.product.ProductSearchCriteria;
import com.shopsphere.catalogservice.product.dto.KeysetPage;
import com.shopsphere.catalogservice.product.dto.ProductResponse;

/**
 * Abstraction over "how do we search products," so the controller doesn't care
 * whether the answer comes from Postgres today or a real search engine tomorrow.
 * Exactly one implementation is active at a time, selected by the
 * {@code catalog.search.engine} property — see {@link JpaProductSearchService} and
 * {@link StubElasticProductSearchService}.
 */
public interface ProductSearchService {

    KeysetPage<ProductResponse> search(ProductSearchCriteria criteria, Long cursor, int size);
}
