package com.example.inventory.service;

import com.example.inventory.dto.ProductRequest;
import com.example.inventory.dto.ProductResponse;
import com.example.inventory.entity.Product;
import com.example.inventory.exception.DuplicateSkuException;
import com.example.inventory.exception.ResourceNotFoundException;
import com.example.inventory.repository.ProductRepository;
import com.example.inventory.repository.StockLevelRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class ProductService {

    private final ProductRepository productRepository;
    private final StockLevelRepository stockLevelRepository;

    public ProductService(ProductRepository productRepository, StockLevelRepository stockLevelRepository) {
        this.productRepository = productRepository;
        this.stockLevelRepository = stockLevelRepository;
    }

    @Transactional
    public ProductResponse create(ProductRequest request) {
        if (productRepository.existsBySku(request.sku())) {
            throw new DuplicateSkuException(request.sku());
        }
        // Stock is managed per warehouse, so any quantityInStock on the request is ignored.
        Product product = new Product(
                request.sku(),
                request.name(),
                request.category(),
                request.unitPrice(),
                request.reorderLevel()
        );
        Product saved = productRepository.save(product);
        return ProductResponse.from(saved, 0);
    }

    @Transactional(readOnly = true)
    public List<ProductResponse> findAll() {
        Map<UUID, Integer> totals = new HashMap<>();
        for (StockLevelRepository.ProductStockTotal total : stockLevelRepository.sumQuantityOnHandGroupedByProduct()) {
            totals.put(total.getProductId(), total.getTotal() == null ? 0 : Math.toIntExact(total.getTotal()));
        }
        return productRepository.findAll().stream()
                .map(product -> ProductResponse.from(product, totals.getOrDefault(product.getId(), 0)))
                .toList();
    }

    @Transactional(readOnly = true)
    public ProductResponse findById(UUID id) {
        Product product = getProduct(id);
        return ProductResponse.from(product, totalOnHand(id));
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
        // quantityInStock is derived from stock levels and can never be changed here.
        product.setUnitPrice(request.unitPrice());
        product.setReorderLevel(request.reorderLevel());
        Product saved = productRepository.saveAndFlush(product);
        return ProductResponse.from(saved, totalOnHand(id));
    }

    @Transactional
    public void delete(UUID id) {
        Product product = getProduct(id);
        stockLevelRepository.deleteAllByProductId(id);
        productRepository.delete(product);
    }

    private Product getProduct(UUID id) {
        return productRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Product", id));
    }

    private int totalOnHand(UUID productId) {
        Long total = stockLevelRepository.sumQuantityOnHandByProductId(productId);
        return total == null ? 0 : Math.toIntExact(total);
    }
}
