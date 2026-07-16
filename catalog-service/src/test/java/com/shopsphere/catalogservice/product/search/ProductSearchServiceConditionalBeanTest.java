package com.shopsphere.catalogservice.product.search;

import com.shopsphere.catalogservice.product.ProductRepository;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * Proves the conditional-bean wiring itself, in complete isolation from Postgres/JPA —
 * no @SpringBootTest, no database. This is exactly the case ApplicationContextRunner
 * exists for: does the *right one* of two mutually-exclusive beans get created for a
 * given property value, and never both at once.
 */
class ProductSearchServiceConditionalBeanTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(SearchBeansOnlyConfig.class)
            .withBean(ProductRepository.class, () -> mock(ProductRepository.class));

    @Test
    void defaultsToJpaImplementationWhenPropertyIsUnset() {
        contextRunner.run(context -> {
            assertThat(context).hasSingleBean(ProductSearchService.class);
            assertThat(context).hasSingleBean(JpaProductSearchService.class);
            assertThat(context).doesNotHaveBean(StubElasticProductSearchService.class);
        });
    }

    @Test
    void selectsJpaImplementationWhenPropertyIsExplicitlyJpa() {
        contextRunner.withPropertyValues("catalog.search.engine=jpa").run(context -> {
            assertThat(context).hasSingleBean(JpaProductSearchService.class);
            assertThat(context).doesNotHaveBean(StubElasticProductSearchService.class);
        });
    }

    @Test
    void selectsStubElasticImplementationWhenPropertyIsElastic() {
        contextRunner.withPropertyValues("catalog.search.engine=elastic").run(context -> {
            assertThat(context).hasSingleBean(ProductSearchService.class);
            assertThat(context).hasSingleBean(StubElasticProductSearchService.class);
            assertThat(context).doesNotHaveBean(JpaProductSearchService.class);
        });
    }

    @Configuration
    @ComponentScan(basePackageClasses = ProductSearchService.class)
    static class SearchBeansOnlyConfig {
    }
}
