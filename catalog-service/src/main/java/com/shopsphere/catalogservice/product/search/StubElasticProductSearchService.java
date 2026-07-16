package com.shopsphere.catalogservice.product.search;

import com.shopsphere.catalogservice.product.ProductSearchCriteria;
import com.shopsphere.catalogservice.product.dto.KeysetPage;
import com.shopsphere.catalogservice.product.dto.ProductResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

/**
 * Stands in for a real Elasticsearch-backed search implementation that doesn't exist
 * yet. Its only job is to prove the conditional-bean wiring genuinely swaps
 * implementations when {@code catalog.search.engine=elastic} — see
 * ProductSearchServiceConditionalBeanTest, which asserts exactly one of this and
 * {@link JpaProductSearchService} is present in the context at a time.
 */
@Service
@ConditionalOnProperty(name = "catalog.search.engine", havingValue = "elastic")
public class StubElasticProductSearchService implements ProductSearchService {

    @Override
    public KeysetPage<ProductResponse> search(ProductSearchCriteria criteria, Long cursor, int size) {
        throw new UnsupportedOperationException(
                "catalog.search.engine=elastic is wired but not implemented — this stub only "
                        + "demonstrates conditional bean selection, it is not a real search backend.");
    }
}
