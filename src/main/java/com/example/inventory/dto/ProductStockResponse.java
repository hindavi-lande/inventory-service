package com.example.inventory.dto;

import java.util.List;
import java.util.UUID;

public record ProductStockResponse(
        UUID productId,
        int totalOnHand,
        int totalReserved,
        int totalAvailable,
        List<WarehouseStock> warehouses
) {
    public record WarehouseStock(
            UUID warehouseId,
            String warehouseCode,
            String warehouseName,
            boolean warehouseActive,
            int quantityOnHand,
            int quantityReserved,
            int quantityAvailable
    ) {
    }
}
