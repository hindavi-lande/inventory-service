package com.example.inventory.service;

import com.example.inventory.exception.InvalidQueryException;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Validated, normalized query for product listing endpoints.
 */
public record ProductQuery(
        String q,
        String category,
        Boolean lowStock,
        int page,
        int size,
        SortSpec sort
) {

    public static final int DEFAULT_PAGE = 0;
    public static final int DEFAULT_SIZE = 20;
    public static final int MAX_SIZE = 100;
    public static final String DEFAULT_SORT = "createdAt,desc";
    public static final String DEFAULT_LOW_STOCK_SORT = "shortfall,desc";
    public static final String SHORTFALL_FIELD = "shortfall";

    private static final List<String> PRODUCT_SORT_FIELDS = List.of(
            "id", "sku", "name", "category", "quantityInStock",
            "unitPrice", "reorderLevel", "createdAt", "updatedAt"
    );

    private static final List<String> LOW_STOCK_SORT_FIELDS = List.of(
            "id", "sku", "name", "category", "quantityInStock",
            "unitPrice", "reorderLevel", SHORTFALL_FIELD, "createdAt", "updatedAt"
    );

    public enum SortDirection {
        ASC,
        DESC
    }

    public record SortSpec(String field, SortDirection direction) {
    }

    public static ProductQuery of(String q, String category, Boolean lowStock,
                                  Integer page, Integer size, String sort) {
        return create(q, category, lowStock, page, size, sort, DEFAULT_SORT, false);
    }

    public static ProductQuery forLowStock(String q, String category,
                                           Integer page, Integer size, String sort) {
        return create(q, category, true, page, size, sort, DEFAULT_LOW_STOCK_SORT, true);
    }

    public static ProductQuery create(String q, String category, Boolean lowStock,
                                      Integer page, Integer size, String sort,
                                      String defaultSort, boolean allowShortfall) {
        String normalizedQ = normalizeText(q);
        String normalizedCategory = normalizeText(category);
        int validatedPage = validatePage(page);
        int validatedSize = validateSize(size);
        SortSpec sortSpec = parseSort(sort, defaultSort, allowShortfall);
        return new ProductQuery(normalizedQ, normalizedCategory, lowStock,
                validatedPage, validatedSize, sortSpec);
    }

    public ProductQuery withLowStock(boolean required) {
        return new ProductQuery(q, category, required, page, size, sort);
    }

    public static String normalizeText(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static int validatePage(Integer page) {
        if (page == null) {
            return DEFAULT_PAGE;
        }
        if (page < 0) {
            throw new InvalidQueryException(
                    "Query parameter 'page' must be greater than or equal to 0 but was " + page);
        }
        return page;
    }

    private static int validateSize(Integer size) {
        if (size == null) {
            return DEFAULT_SIZE;
        }
        if (size < 1) {
            throw new InvalidQueryException(
                    "Query parameter 'size' must be at least 1 but was " + size);
        }
        if (size > MAX_SIZE) {
            throw new InvalidQueryException(
                    "Query parameter 'size' must not exceed " + MAX_SIZE + " but was " + size);
        }
        return size;
    }

    private static SortSpec parseSort(String sort, String defaultSort, boolean allowShortfall) {
        String raw = (sort == null || sort.trim().isEmpty()) ? defaultSort : sort.trim();
        String[] parts = raw.split(",", -1);
        if (parts.length > 2) {
            throw new InvalidQueryException(
                    "Invalid sort parameter '" + raw + "': expected format 'field,direction'");
        }
        String requestedField = parts[0].trim();
        if (requestedField.isEmpty()) {
            throw new InvalidQueryException(
                    "Invalid sort parameter '" + raw + "': sort field must not be empty");
        }
        List<String> allowedFields = allowShortfall ? LOW_STOCK_SORT_FIELDS : PRODUCT_SORT_FIELDS;
        String field = allowedFields.stream()
                .filter(candidate -> candidate.equalsIgnoreCase(requestedField))
                .findFirst()
                .orElseThrow(() -> new InvalidQueryException(
                        "Unsupported sort field '" + requestedField + "'. Allowed sort fields: "
                                + String.join(", ", allowedFields)));

        String requestedDirection = parts.length == 2 ? parts[1].trim() : "asc";
        SortDirection direction;
        if (requestedDirection.equalsIgnoreCase("asc")) {
            direction = SortDirection.ASC;
        } else if (requestedDirection.equalsIgnoreCase("desc")) {
            direction = SortDirection.DESC;
        } else {
            throw new InvalidQueryException(
                    "Unsupported sort direction '" + requestedDirection + "'. Allowed sort directions: asc, desc");
        }
        return new SortSpec(field, direction);
    }

    public static Set<String> productSortFields() {
        return Set.copyOf(PRODUCT_SORT_FIELDS);
    }

    public static Set<String> lowStockSortFields() {
        return Set.copyOf(LOW_STOCK_SORT_FIELDS);
    }

    public String normalizedQ() {
        return q == null ? null : q.toLowerCase(Locale.ROOT);
    }

    public String normalizedCategory() {
        return category == null ? null : category.toLowerCase(Locale.ROOT);
    }
}
