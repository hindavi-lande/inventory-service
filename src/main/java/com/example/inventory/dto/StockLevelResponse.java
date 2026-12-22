package com.example.inventory.dto;

import com.example.inventory.entity.StockLevel;

import java.time.Instant;
import java.util.UUID;

public record StockLevelResponse(
        UUID id,
        UUID productId,
        UUID warehouseId,
        int quantityOnHand,
        int quantityReserved,
        int quantityAvailable,
        long version,
        Instant createdAt,
        Instant updatedAt
) {
    public static StockLevelResponse from(StockLevel level) {
        return new StockLevelResponse(
                level.getId(),
                level.getProductId(),
                level.getWarehouseId(),
                level.getQuantityOnHand(),
                level.getQuantityReserved(),
                level.getQuantityAvailable(),
                level.getVersion(),
                level.getCreatedAt(),
                level.getUpdatedAt()
        );
    }
}
