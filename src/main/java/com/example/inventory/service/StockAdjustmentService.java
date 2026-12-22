package com.example.inventory.service;

import com.example.inventory.dto.StockAdjustmentRequest;
import com.example.inventory.dto.StockAdjustmentResponse;
import com.example.inventory.entity.Product;
import com.example.inventory.entity.StockAdjustment;
import com.example.inventory.entity.StockAdjustmentType;
import com.example.inventory.exception.FieldValidationException;
import com.example.inventory.exception.InsufficientStockException;
import com.example.inventory.exception.ResourceNotFoundException;
import com.example.inventory.repository.ProductRepository;
import com.example.inventory.repository.StockAdjustmentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Product", productId));

        Map<String, String> fieldErrors = new LinkedHashMap<>();
        StockAdjustmentType type = parseType(request.type(), fieldErrors);
        Integer quantityDelta = request.quantityDelta();
        if (quantityDelta == null) {
            fieldErrors.put("quantityDelta", "quantityDelta is required");
        } else if (quantityDelta == 0) {
            fieldErrors.put("quantityDelta", "quantityDelta must not be zero");
        }
        if (!fieldErrors.isEmpty()) {
            throw new FieldValidationException(fieldErrors);
        }

        long resultingQuantity = (long) product.getQuantityInStock() + quantityDelta;
        if (resultingQuantity < 0) {
            throw new InsufficientStockException(productId, product.getQuantityInStock(), quantityDelta);
        }
        if (resultingQuantity > Integer.MAX_VALUE) {
            Map<String, String> overflow = new LinkedHashMap<>();
            overflow.put("quantityDelta", "quantityDelta would exceed maximum stock quantity");
            throw new FieldValidationException(overflow);
        }

        product.setQuantityInStock((int) resultingQuantity);
        productRepository.saveAndFlush(product);

        StockAdjustment adjustment = new StockAdjustment(
                productId,
                type,
                quantityDelta,
                (int) resultingQuantity,
                request.reason(),
                request.performedBy()
        );
        return StockAdjustmentResponse.from(stockAdjustmentRepository.saveAndFlush(adjustment));
    }

    @Transactional(readOnly = true)
    public List<StockAdjustmentResponse> list(UUID productId, StockAdjustmentType type) {
        if (!productRepository.existsById(productId)) {
            throw new ResourceNotFoundException("Product", productId);
        }
        List<StockAdjustment> adjustments = type == null
                ? stockAdjustmentRepository.findByProductIdOrderByTimestampDescIdDesc(productId)
                : stockAdjustmentRepository.findByProductIdAndTypeOrderByTimestampDescIdDesc(productId, type);
        return adjustments.stream()
                .map(StockAdjustmentResponse::from)
                .toList();
    }

    private StockAdjustmentType parseType(String rawType, Map<String, String> fieldErrors) {
        if (rawType == null || rawType.isBlank()) {
            fieldErrors.put("type", "type is required");
            return null;
        }
        try {
            return StockAdjustmentType.valueOf(rawType.trim());
        } catch (IllegalArgumentException ex) {
            fieldErrors.put("type", "must be one of RECEIPT, SALE, DAMAGE, RETURN, CORRECTION");
            return null;
        }
    }
}
