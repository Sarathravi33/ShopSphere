package com.shopsphere.catalogservice.product;

import com.shopsphere.catalogservice.product.dto.KeysetPage;
import com.shopsphere.catalogservice.product.dto.ProductResponse;
import com.shopsphere.catalogservice.product.search.ProductSearchService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Transactional
class ProductKeysetPaginationTest {

    @Autowired
    private ProductRepository productRepository;
    @Autowired
    private ProductSearchService productSearchService;

    private List<Long> seedFiveProductsInOneCategory() {
        return java.util.stream.IntStream.rangeClosed(1, 5)
                .mapToObj(i -> productRepository.save(new Product(
                        "SKU-PAGE-" + i, "Keyset Test Product " + i, "seeded for pagination test",
                        "keyset-demo", BigDecimal.valueOf(10 * i), 5, true)))
                .map(Product::getId)
                .toList();
    }

    @Test
    void firstPageReturnsRequestedSizeAndSignalsMore() {
        seedFiveProductsInOneCategory();
        ProductSearchCriteria criteria = new ProductSearchCriteria("keyset-demo", null, null, null);

        KeysetPage<ProductResponse> page = productSearchService.search(criteria, null, 3);

        assertThat(page.items()).hasSize(3);
        assertThat(page.hasMore()).isTrue();
        assertThat(page.nextCursor()).isEqualTo(page.items().get(2).id());
    }

    @Test
    void secondPageUsesReturnedCursorAndSignalsNoMore() {
        List<Long> ids = seedFiveProductsInOneCategory();
        ProductSearchCriteria criteria = new ProductSearchCriteria("keyset-demo", null, null, null);

        KeysetPage<ProductResponse> firstPage = productSearchService.search(criteria, null, 3);
        KeysetPage<ProductResponse> secondPage = productSearchService.search(criteria, firstPage.nextCursor(), 3);

        assertThat(secondPage.items()).hasSize(2);
        assertThat(secondPage.hasMore()).isFalse();
        assertThat(secondPage.nextCursor()).isNull();

        List<Long> allReturnedIds = new java.util.ArrayList<>();
        firstPage.items().forEach(p -> allReturnedIds.add(p.id()));
        secondPage.items().forEach(p -> allReturnedIds.add(p.id()));
        assertThat(allReturnedIds).containsExactlyElementsOf(ids);
    }

    @Test
    void priceFilterExcludesProductsOutsideRange() {
        seedFiveProductsInOneCategory(); // prices 10, 20, 30, 40, 50
        ProductSearchCriteria criteria = new ProductSearchCriteria(
                "keyset-demo", BigDecimal.valueOf(20), BigDecimal.valueOf(40), null);

        KeysetPage<ProductResponse> page = productSearchService.search(criteria, null, 10);

        // Not flushed/cleared first, so these are still the same JVM-side entities
        // seeded above — compare by numeric value, not scale, since a fresh read from
        // Postgres would come back as NUMERIC(12,2) (scale 2) rather than scale 0.
        assertThat(page.items()).extracting(ProductResponse::price)
                .usingElementComparator(java.util.Comparator.comparing(BigDecimal::doubleValue))
                .containsExactly(BigDecimal.valueOf(20), BigDecimal.valueOf(30), BigDecimal.valueOf(40));
    }
}
