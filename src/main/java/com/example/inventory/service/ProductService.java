package com.example.inventory.service;

import com.example.inventory.dto.LowStockProductResponse;
import com.example.inventory.dto.PageResponse;
import com.example.inventory.dto.ProductRequest;
import com.example.inventory.dto.ProductResponse;
import com.example.inventory.entity.Product;
import com.example.inventory.exception.DuplicateSkuException;
import com.example.inventory.exception.ResourceNotFoundException;
import com.example.inventory.repository.ProductQueryRepository;
import com.example.inventory.repository.ProductRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class ProductService {

    private final ProductRepository productRepository;
    private final ProductQueryRepository productQueryRepository;

    public ProductService(ProductRepository productRepository,
                          ProductQueryRepository productQueryRepository) {
        this.productRepository = productRepository;
        this.productQueryRepository = productQueryRepository;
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
    public List<ProductResponse> findAll() {
        return productRepository.findAll().stream()
                .map(ProductResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public PageResponse<ProductResponse> search(ProductQuery query) {
        return PageResponse.from(productQueryRepository.findAll(query), ProductResponse::from);
    }

    @Transactional(readOnly = true)
    public PageResponse<LowStockProductResponse> findLowStock(ProductQuery query) {
        ProductQuery lowStockQuery = query.withLowStock(true);
        return PageResponse.from(productQueryRepository.findAll(lowStockQuery),
                LowStockProductResponse::from);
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
