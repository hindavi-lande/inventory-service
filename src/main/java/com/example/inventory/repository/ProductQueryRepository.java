package com.example.inventory.repository;

import com.example.inventory.entity.Product;
import com.example.inventory.service.ProductQuery;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Criteria API based search for products with optional filters, sorting and pagination.
 */
@Repository
public class ProductQueryRepository {

    private static final char LIKE_ESCAPE = '\\';

    private final EntityManager entityManager;

    public ProductQueryRepository(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    public Page<Product> findAll(ProductQuery query) {
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        long total = count(cb, query);
        PageRequest pageable = PageRequest.of(query.page(), query.size());
        long offset = (long) query.page() * query.size();

        if (total == 0 || offset >= total || offset > Integer.MAX_VALUE) {
            return new PageImpl<>(List.of(), pageable, total);
        }

        CriteriaQuery<Product> contentQuery = cb.createQuery(Product.class);
        Root<Product> root = contentQuery.from(Product.class);
        contentQuery.select(root);
        List<Predicate> predicates = buildPredicates(cb, root, query);
        if (!predicates.isEmpty()) {
            contentQuery.where(predicates.toArray(new Predicate[0]));
        }
        contentQuery.orderBy(buildOrder(cb, root, query.sort()));

        TypedQuery<Product> typedQuery = entityManager.createQuery(contentQuery);
        typedQuery.setFirstResult((int) offset);
        typedQuery.setMaxResults(query.size());
        List<Product> content = typedQuery.getResultList();

        return new PageImpl<>(content, pageable, total);
    }

    private long count(CriteriaBuilder cb, ProductQuery query) {
        CriteriaQuery<Long> countQuery = cb.createQuery(Long.class);
        Root<Product> root = countQuery.from(Product.class);
        countQuery.select(cb.count(root));
        List<Predicate> predicates = buildPredicates(cb, root, query);
        if (!predicates.isEmpty()) {
            countQuery.where(predicates.toArray(new Predicate[0]));
        }
        return entityManager.createQuery(countQuery).getSingleResult();
    }

    private List<Predicate> buildPredicates(CriteriaBuilder cb, Root<Product> root, ProductQuery query) {
        List<Predicate> predicates = new ArrayList<>();

        if (query.q() != null) {
            String pattern = "%" + escapeLike(query.normalizedQ()) + "%";
            Expression<String> name = cb.lower(root.<String>get("name"));
            Expression<String> sku = cb.lower(root.<String>get("sku"));
            predicates.add(cb.or(
                    cb.like(name, pattern, LIKE_ESCAPE),
                    cb.like(sku, pattern, LIKE_ESCAPE)
            ));
        }

        if (query.category() != null) {
            predicates.add(cb.equal(
                    cb.lower(root.<String>get("category")),
                    query.normalizedCategory()
            ));
        }

        if (query.lowStock() != null) {
            Expression<Integer> inStock = root.get("quantityInStock");
            Expression<Integer> reorderLevel = root.get("reorderLevel");
            if (query.lowStock()) {
                predicates.add(cb.lessThanOrEqualTo(inStock, reorderLevel));
            } else {
                predicates.add(cb.greaterThan(inStock, reorderLevel));
            }
        }

        return predicates;
    }

    private List<Order> buildOrder(CriteriaBuilder cb, Root<Product> root, ProductQuery.SortSpec sort) {
        List<Order> orders = new ArrayList<>();

        if (ProductQuery.SHORTFALL_FIELD.equals(sort.field())) {
            Expression<Integer> shortfall = cb.diff(
                    root.<Integer>get("reorderLevel"), root.<Integer>get("quantityInStock"));
            orders.add(direction(cb, shortfall, sort.direction()));
        } else {
            Expression<Object> field = root.get(sort.field());
            orders.add(direction(cb, field, sort.direction()));
        }

        if (!"id".equals(sort.field())) {
            orders.add(cb.asc(root.<Object>get("id")));
        }
        return orders;
    }

    private <T> Order direction(CriteriaBuilder cb, Expression<T> expression,
                                ProductQuery.SortDirection direction) {
        return direction == ProductQuery.SortDirection.DESC
                ? cb.desc(expression)
                : cb.asc(expression);
    }

    private static String escapeLike(String value) {
        String escaped = value.toLowerCase(Locale.ROOT)
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
        return escaped;
    }
}
