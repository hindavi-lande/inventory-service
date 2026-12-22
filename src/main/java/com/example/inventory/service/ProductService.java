package com.example.inventory.service;

import com.example.inventory.dto.LowStockProductResponse;
import com.example.inventory.dto.PageResponse;
import com.example.inventory.dto.ProductRequest;
import com.example.inventory.dto.ProductResponse;
import com.example.inventory.entity.Product;
import com.example.inventory.exception.BadRequestException;
import com.example.inventory.exception.DuplicateSkuException;
import com.example.inventory.exception.ResourceNotFoundException;
import com.example.inventory.repository.ProductRepository;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Service
public class ProductService {

    private static final int DEFAULT_PAGE = 0;
    private static final int DEFAULT_SIZE = 20;
    private static final int MAX_SIZE = 100;

    private static final Set<String> PRODUCT_SORT_FIELDS = Set.of(
            "id", "sku", "name", "category", "quantityInStock",
            "unitPrice", "reorderLevel", "createdAt", "updatedAt"
    );
    private static final Set<String> LOW_STOCK_SORT_FIELDS;

    static {
        Set<String> fields = new LinkedHashSet<>(PRODUCT_SORT_FIELDS);
        fields.add("shortfall");
        LOW_STOCK_SORT_FIELDS = Set.copyOf(fields);
    }

    private final ProductRepository productRepository;

    public ProductService(ProductRepository productRepository) {
        this.productRepository = productRepository;
    }

    @Transactional
    public ProductResponse create(ProductRequest request) {
        if (productRepository.existsBySku(request.sku())) {
            throw new DuplicateSkuException(request.sku());
        }
        Product product = new Product(
                request.sku(),
                request.name(),
                request.category(),
                request.quantityInStock(),
                request.unitPrice(),
                request.reorderLevel()
        );
        return ProductResponse.from(productRepository.save(product));
    }

    @Transactional(readOnly = true)
    public PageResponse<ProductResponse> search(String q, String category, Boolean lowStock,
                                                Integer page, Integer size, String sort) {
        Pageable pageable = buildPageable(page, size, sort, PRODUCT_SORT_FIELDS, "createdAt,desc");

        List<Specification<Product>> specifications = new ArrayList<>();
        String query = trimToNull(q);
        String categoryFilter = trimToNull(category);

        if (query != null) {
            String pattern = "%" + query.toLowerCase(Locale.ROOT) + "%";
            specifications.add((root, cq, cb) -> cb.or(
                    cb.like(cb.lower(root.<String>get("name")), pattern),
                    cb.like(cb.lower(root.<String>get("sku")), pattern)
            ));
        }
        if (categoryFilter != null) {
            String normalizedCategory = categoryFilter.toLowerCase(Locale.ROOT);
            specifications.add((root, cq, cb) ->
                    cb.equal(cb.lower(root.<String>get("category")), normalizedCategory));
        }
        if (Boolean.TRUE.equals(lowStock)) {
            specifications.add((root, cq, cb) ->
                    cb.lessThanOrEqualTo(root.<Integer>get("quantityInStock"), root.<Integer>get("reorderLevel")));
        }

        Specification<Product> spec = Specification.allOf(specifications);
        Page<Product> result = productRepository.findAll(spec, pageable);
        return PageResponse.from(result, ProductResponse::from);
    }

    @Transactional(readOnly = true)
    public PageResponse<LowStockProductResponse> lowStockReport(String q, String category,
                                                               Integer page, Integer size, String sort) {
        Pageable pageable = buildPageable(page, size, sort, LOW_STOCK_SORT_FIELDS, "shortfall,desc");
        Page<Product> result = productRepository.findLowStock(trimToNull(q), trimToNull(category), pageable);
        return PageResponse.from(result, LowStockProductResponse::from);
    }

    private Pageable buildPageable(Integer page, Integer size, String sortParam,
                                   Set<String> allowedFields, String defaultSort) {
        int resolvedPage = page == null ? DEFAULT_PAGE : page;
        if (resolvedPage < 0) {
            throw new BadRequestException("page must be greater than or equal to 0");
        }
        int resolvedSize = size == null ? DEFAULT_SIZE : size;
        if (resolvedSize <= 0) {
            throw new BadRequestException("size must be greater than 0");
        }
        if (resolvedSize > MAX_SIZE) {
            throw new BadRequestException("size must not exceed " + MAX_SIZE);
        }
        Sort sort = parseSort(sortParam, allowedFields, defaultSort);
        return PageRequest.of(resolvedPage, resolvedSize, sort);
    }

    private Sort parseSort(String sortParam, Set<String> allowedFields, String defaultSort) {
        String effective = sortParam == null || sortParam.trim().isEmpty() ? defaultSort : sortParam.trim();
        String[] parts = effective.split(",", -1);
        if (parts.length > 2) {
            throw new BadRequestException(
                    "Invalid sort parameter '" + sortParam + "'. Expected format: field,direction");
        }
        String field = parts[0].trim();
        if (field.isEmpty() || !allowedFields.contains(field)) {
            throw new BadRequestException(
                    "Invalid sort field '" + field + "'. Allowed fields: " + String.join(", ", allowedFields));
        }
        String direction = parts.length == 2 ? parts[1].trim().toLowerCase(Locale.ROOT) : "asc";
        Sort.Direction resolvedDirection;
        if ("asc".equals(direction)) {
            resolvedDirection = Sort.Direction.ASC;
        } else if ("desc".equals(direction)) {
            resolvedDirection = Sort.Direction.DESC;
        } else {
            throw new BadRequestException(
                    "Invalid sort direction '" + parts[1].trim() + "'. Allowed directions: asc, desc");
        }
        return Sort.by(resolvedDirection, field);
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    @Transactional(readOnly = true)
    public ProductResponse findById(UUID id) {
        return ProductResponse.from(getProduct(id));
    }

    @Transactional
    public ProductResponse update(UUID id, ProductRequest request) {
        Product product = getProduct(id);
        if (productRepository.existsBySkuAndIdNot(request.sku(), id)) {
            throw new DuplicateSkuException(request.sku());
        }
        product.setSku(request.sku());
        product.setName(request.name());
        product.setCategory(request.category());
        product.setQuantityInStock(request.quantityInStock());
        product.setUnitPrice(request.unitPrice());
        product.setReorderLevel(request.reorderLevel());
        return ProductResponse.from(productRepository.saveAndFlush(product));
    }

    @Transactional
    public void delete(UUID id) {
        Product product = getProduct(id);
        productRepository.delete(product);
    }

    private Product getProduct(UUID id) {
        return productRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Product", id));
    }
}
