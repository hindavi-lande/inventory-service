package com.example.inventory.service;

import com.example.inventory.dto.ProductRequest;
import com.example.inventory.dto.ProductResponse;
import com.example.inventory.entity.Product;
import com.example.inventory.entity.StockAdjustment;
import com.example.inventory.entity.StockAdjustmentType;
import com.example.inventory.exception.DuplicateSkuException;
import com.example.inventory.exception.ResourceNotFoundException;
import com.example.inventory.repository.ProductRepository;
import com.example.inventory.repository.StockAdjustmentRepository;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class ProductService {

    private static final String SYSTEM_ACTOR = "system";

    private final ProductRepository productRepository;
    private final StockAdjustmentRepository stockAdjustmentRepository;

    public ProductService(ProductRepository productRepository,
                          StockAdjustmentRepository stockAdjustmentRepository) {
        this.productRepository = productRepository;
        this.stockAdjustmentRepository = stockAdjustmentRepository;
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
        return ProductResponse.from(productRepository.saveAndFlush(product));
    }

    @Transactional(readOnly = true)
    public List<ProductResponse> findAll() {
        return productRepository.findAll().stream()
                .map(ProductResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public ProductResponse findById(UUID id) {
        return ProductResponse.from(getProduct(id));
    }

    @Transactional
    public ProductResponse update(UUID id, ProductRequest request) {
        Product product = getProduct(id);
        if (request.version() != null && !request.version().equals(product.getVersion())) {
            throw new ObjectOptimisticLockingFailureException(Product.class, id);
        }
        if (productRepository.existsBySkuAndIdNot(request.sku(), id)) {
            throw new DuplicateSkuException(request.sku());
        }
        int previousQuantity = product.getQuantityInStock();
        product.setSku(request.sku());
        product.setName(request.name());
        product.setCategory(request.category());
        product.setQuantityInStock(request.quantityInStock());
        product.setUnitPrice(request.unitPrice());
        product.setReorderLevel(request.reorderLevel());
        Product saved = productRepository.saveAndFlush(product);

        int quantityDelta = request.quantityInStock() - previousQuantity;
        if (quantityDelta != 0) {
            StockAdjustment adjustment = new StockAdjustment(
                    id,
                    StockAdjustmentType.CORRECTION,
                    quantityDelta,
                    request.quantityInStock(),
                    "Stock quantity updated via PUT /api/products/" + id
                            + " from " + previousQuantity + " to " + request.quantityInStock(),
                    SYSTEM_ACTOR
            );
            stockAdjustmentRepository.saveAndFlush(adjustment);
        }
        return ProductResponse.from(saved);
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
