package com.example.inventory.dto;

import java.math.BigDecimal;

public record StockExportRow(
        String sku,
        String name,
        String category,
        String warehouseCode,
        int quantityOnHand,
        int quantityReserved,
        BigDecimal unitPrice,
        int reorderLevel
) {
}
