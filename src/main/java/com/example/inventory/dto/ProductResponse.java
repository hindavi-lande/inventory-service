package com.example.inventory.dto;

import com.example.inventory.entity.Product;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ProductResponse(
        UUID id,
        String sku,
        String name,
        String category,
        int quantityInStock,
        BigDecimal unitPrice,
        int reorderLevel,
        Instant createdAt,
        Instant updatedAt
) {
    /**
     * @param quantityInStock derived total of on-hand stock across all warehouses
     */
    public static ProductResponse from(Product product, int quantityInStock) {
        return new ProductResponse(
                product.getId(),
                product.getSku(),
                product.getName(),
                product.getCategory(),
                quantityInStock,
                product.getUnitPrice(),
                product.getReorderLevel(),
                product.getCreatedAt(),
                product.getUpdatedAt()
        );
    }
}
