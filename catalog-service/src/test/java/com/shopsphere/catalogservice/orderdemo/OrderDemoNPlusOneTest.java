package com.shopsphere.catalogservice.orderdemo;

import com.shopsphere.catalogservice.product.Product;
import com.shopsphere.catalogservice.product.ProductRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves the N+1 problem concretely: reproduces it against the naive load path, then
 * proves the @EntityGraph fix on {@link DemoOrderRepository#findByIdWithItemsAndProducts}
 * collapses it to a single query. See docs/adr/0007-n-plus-one-fix.md.
 *
 * {@code @Transactional} here rolls back everything seeded in {@link #seedOrderWithFiveItems()}
 * after each test — this runs against the real native Postgres catalog_db (no
 * Testcontainers in this project, see scripts.md), so leaving no residue matters.
 */
@SpringBootTest
@Transactional
class OrderDemoNPlusOneTest {

    @Autowired
    private OrderDemoService orderDemoService;
    @Autowired
    private DemoOrderRepository demoOrderRepository;
    @Autowired
    private ProductRepository productRepository;
    @Autowired
    private EntityManager entityManager;
    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private Long orderId;

    @BeforeEach
    void seedOrderWithFiveItems() {
        List<Product> products = IntStream.rangeClosed(1, 5)
                .mapToObj(i -> productRepository.save(new Product(
                        "SKU-N1-" + i, "N+1 Test Product " + i, "seeded for OrderDemoNPlusOneTest",
                        "n1-demo", BigDecimal.TEN, 10, true)))
                .toList();

        DemoOrder order = new DemoOrder("customer-n1-test");
        products.forEach(product -> order.addItem(new DemoOrderItem(product, 1, product.getPrice())));
        demoOrderRepository.save(order);
        orderId = order.getId();

        // Force the next reads to hit the database instead of the first-level cache
        // still holding the entities we just inserted in this same transaction.
        entityManager.flush();
        entityManager.clear();
        statistics().clear();
    }

    private Statistics statistics() {
        return entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
    }

    @Test
    void naiveLoadIssuesOneQueryPerItem() {
        orderDemoService.getOrderNaive(orderId);

        // 1 (the order itself) + 1 (the items collection) + 5 (one per item's product,
        // since @ManyToOne is LAZY but not batched or joined) = 7.
        assertThat(statistics().getPrepareStatementCount()).isEqualTo(7);
    }

    @Test
    void fixedLoadIssuesExactlyOneQuery() {
        orderDemoService.getOrderFixed(orderId);

        assertThat(statistics().getPrepareStatementCount()).isEqualTo(1);
    }

    @Test
    void fixedLoadIsCheaperThanNaiveLoadRegardlessOfExactCounts() {
        orderDemoService.getOrderNaive(orderId);
        long naiveCount = statistics().getPrepareStatementCount();

        entityManager.clear();
        statistics().clear();

        orderDemoService.getOrderFixed(orderId);
        long fixedCount = statistics().getPrepareStatementCount();

        assertThat(fixedCount).isLessThan(naiveCount);
    }
}
