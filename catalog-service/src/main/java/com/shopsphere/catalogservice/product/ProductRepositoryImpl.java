package com.shopsphere.catalogservice.product;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;

import java.util.ArrayList;
import java.util.List;

/**
 * Naming convention Spring Data auto-detects: {@code ProductRepository} extends
 * {@code ProductRepositoryCustom}, and this class (named exactly
 * {@code <RepositoryName>Impl}) is picked up automatically as its implementation —
 * no manual wiring/registration needed.
 */
public class ProductRepositoryImpl implements ProductRepositoryCustom {

    @PersistenceContext
    private EntityManager entityManager;

    /**
     * {@inheritDoc}
     *
     * <p>Builds the query by hand with {@link CriteriaBuilder} rather than going
     * through {@code JpaSpecificationExecutor.findAll(Specification, Pageable)},
     * specifically to avoid the COUNT query that method always issues alongside the
     * content query — see docs/adr/0006-keyset-vs-offset-pagination.md.
     */
    @Override
    public List<Product> searchKeyset(ProductSearchCriteria criteria, Long cursorId, int limit) {
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<Product> query = cb.createQuery(Product.class);
        Root<Product> root = query.from(Product.class);

        // Reuse the same filter Specifications the JPA search path uses, so "faceted
        // filters" stay defined in exactly one place regardless of which query
        // strategy applies them.
        List<Predicate> predicates = new ArrayList<>();
        Predicate filterPredicate = ProductSpecifications.fromCriteria(criteria).toPredicate(root, query, cb);
        if (filterPredicate != null) {
            predicates.add(filterPredicate);
        }
        if (cursorId != null) {
            predicates.add(cb.greaterThan(root.get("id"), cursorId));
        }

        query.where(predicates.toArray(new Predicate[0]));
        query.orderBy(cb.asc(root.get("id")));

        return entityManager.createQuery(query)
                .setMaxResults(limit)
                .getResultList();
    }
}
