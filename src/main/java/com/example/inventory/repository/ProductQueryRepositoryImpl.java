package com.example.inventory.repository;

import com.example.inventory.entity.Product;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class ProductQueryRepositoryImpl implements ProductQueryRepository {

    @PersistenceContext
    private EntityManager entityManager;

    @Override
    public Page<Product> findLowStock(String q, String category, Pageable pageable) {
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();

        CriteriaQuery<Product> query = cb.createQuery(Product.class);
        Root<Product> root = query.from(Product.class);
        query.where(buildPredicates(cb, root, q, category));
        query.orderBy(buildOrders(cb, root, pageable.getSort()));

        TypedQuery<Product> typedQuery = entityManager.createQuery(query);
        typedQuery.setFirstResult((int) pageable.getOffset());
        typedQuery.setMaxResults(pageable.getPageSize());
        List<Product> content = typedQuery.getResultList();

        CriteriaQuery<Long> countQuery = cb.createQuery(Long.class);
        Root<Product> countRoot = countQuery.from(Product.class);
        countQuery.select(cb.count(countRoot));
        countQuery.where(buildPredicates(cb, countRoot, q, category));
        long total = entityManager.createQuery(countQuery).getSingleResult();

        return new PageImpl<>(content, pageable, total);
    }

    private Predicate[] buildPredicates(CriteriaBuilder cb, Root<Product> root, String q, String category) {
        List<Predicate> predicates = new ArrayList<>();
        predicates.add(cb.lessThanOrEqualTo(root.<Integer>get("quantityInStock"), root.<Integer>get("reorderLevel")));

        if (q != null && !q.trim().isEmpty()) {
            String pattern = "%" + q.trim().toLowerCase(Locale.ROOT) + "%";
            predicates.add(cb.or(
                    cb.like(cb.lower(root.<String>get("name")), pattern),
                    cb.like(cb.lower(root.<String>get("sku")), pattern)
            ));
        }
        if (category != null && !category.trim().isEmpty()) {
            predicates.add(cb.equal(cb.lower(root.<String>get("category")), category.trim().toLowerCase(Locale.ROOT)));
        }
        return predicates.toArray(new Predicate[0]);
    }

    private List<Order> buildOrders(CriteriaBuilder cb, Root<Product> root, Sort sort) {
        List<Order> orders = new ArrayList<>();
        for (Sort.Order order : sort) {
            Expression<?> expression;
            if ("shortfall".equals(order.getProperty())) {
                expression = cb.diff(root.<Integer>get("reorderLevel"), root.<Integer>get("quantityInStock"));
            } else {
                expression = root.get(order.getProperty());
            }
            orders.add(order.isAscending() ? cb.asc(expression) : cb.desc(expression));
        }
        if (orders.isEmpty()) {
            orders.add(cb.desc(cb.diff(root.<Integer>get("reorderLevel"), root.<Integer>get("quantityInStock"))));
        }
        return orders;
    }
}
