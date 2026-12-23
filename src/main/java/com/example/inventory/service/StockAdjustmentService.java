package com.example.inventory.service;

import com.example.inventory.dto.StockAdjustmentRequest;
import com.example.inventory.dto.StockAdjustmentResponse;
import com.example.inventory.entity.Product;
import com.example.inventory.entity.StockAdjustment;
import com.example.inventory.exception.InsufficientStockException;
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
    public StockAdjustmentResponse adjust(UUID productId, StockAdjustmentRequest request) {
        if (request.delta() == null || request.delta() == 0) {
            throw new IllegalArgumentException("Adjustment delta must not be zero");
        }
        Product product = productRepository.findByIdForUpdate(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Product", productId));

        int previousQuantity = product.getQuantityInStock();
        long resultingQuantity = (long) previousQuantity + request.delta();
        if (resultingQuantity < 0) {
            throw new InsufficientStockException(request.delta(), previousQuantity);
        }
        if (resultingQuantity > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Resulting quantity exceeds supported range");
        }

        int resulting = (int) resultingQuantity;
        product.setQuantityInStock(resulting);
        productRepository.saveAndFlush(product);

        StockAdjustment adjustment = new StockAdjustment(
                productId,
                request.delta(),
                previousQuantity,
                resulting,
                request.reason()
        );
        return StockAdjustmentResponse.from(stockAdjustmentRepository.saveAndFlush(adjustment));
    }

    @Transactional(readOnly = true)
    public List<StockAdjustmentResponse> findByProductId(UUID productId) {
        if (!productRepository.existsById(productId)) {
            throw new ResourceNotFoundException("Product", productId);
        }
        return stockAdjustmentRepository.findByProductIdOrderByCreatedAtDesc(productId).stream()
                .map(StockAdjustmentResponse::from)
                .toList();
    }
}
