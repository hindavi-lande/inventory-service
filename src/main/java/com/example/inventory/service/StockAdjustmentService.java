package com.example.inventory.service;

import com.example.inventory.dto.StockAdjustmentRequest;
import com.example.inventory.dto.StockAdjustmentResponse;
import com.example.inventory.entity.AdjustmentType;
import com.example.inventory.entity.Product;
import com.example.inventory.entity.StockAdjustment;
import com.example.inventory.exception.InsufficientStockException;
import com.example.inventory.exception.InvalidAdjustmentException;
import com.example.inventory.exception.ResourceNotFoundException;
import com.example.inventory.repository.ProductRepository;
import com.example.inventory.repository.StockAdjustmentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class StockAdjustmentService {

    private final ProductRepository productRepository;
    private final StockAdjustmentRepository stockAdjustmentRepository;

    public StockAdjustmentService(ProductRepository productRepository,
                                  StockAdjustmentRepository stockAdjustmentRepository) {
        this.productRepository = productRepository;
        this.stockAdjustmentRepository = stockAdjustmentRepository;
    }

    @Transactional
    public StockAdjustmentResponse create(UUID productId, StockAdjustmentRequest request) {
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Product", productId));

        AdjustmentType type;
        try {
            type = AdjustmentType.valueOf(request.type());
        } catch (IllegalArgumentException | NullPointerException ex) {
            throw new InvalidAdjustmentException("type",
                    "must be one of RECEIPT, SALE, DAMAGE, RETURN, CORRECTION");
        }

        if (request.quantityDelta() == 0) {
            throw new InvalidAdjustmentException("quantityDelta", "must not be zero");
        }

        int currentQuantity = product.getQuantityInStock();
        int quantityDelta = request.quantityDelta();
        int newQuantity = currentQuantity + quantityDelta;
        if (newQuantity < 0) {
            throw new InsufficientStockException(productId, currentQuantity, quantityDelta);
        }

        product.setQuantityInStock(newQuantity);
        productRepository.saveAndFlush(product);

        StockAdjustment adjustment = new StockAdjustment(
                product,
                type,
                quantityDelta,
                newQuantity,
                request.reason(),
                request.performedBy()
        );
        stockAdjustmentRepository.saveAndFlush(adjustment);
        return StockAdjustmentResponse.from(adjustment);
    }

    @Transactional(readOnly = true)
    public List<StockAdjustmentResponse> list(UUID productId, AdjustmentType type) {
        if (!productRepository.existsById(productId)) {
            throw new ResourceNotFoundException("Product", productId);
        }
        List<StockAdjustment> adjustments = type == null
                ? stockAdjustmentRepository.findByProductIdOrderByCreatedAtDescIdDesc(productId)
                : stockAdjustmentRepository.findByProductIdAndTypeOrderByCreatedAtDescIdDesc(productId, type);
        return adjustments.stream()
                .map(StockAdjustmentResponse::from)
                .toList();
    }
}
