package com.example.inventory.dto;

import com.example.inventory.entity.Product;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record LowStockProductResponse(
        UUID id,
        String sku,
        String name,
        String category,
        int quantityInStock,
        BigDecimal unitPrice,
        int reorderLevel,
        int shortfall,
        Instant createdAt,
        Instant updatedAt
) {
    public static LowStockProductResponse from(Product product) {
        int shortfall = Math.max(product.getReorderLevel() - product.getQuantityInStock(), 0);
        return new LowStockProductResponse(
                product.getId(),
                product.getSku(),
                product.getName(),
                product.getCategory(),
                product.getQuantityInStock(),
                product.getUnitPrice(),
                product.getReorderLevel(),
                shortfall,
                product.getCreatedAt(),
                product.getUpdatedAt()
        );
    }
}
