package com.example.inventory.service.imports;

import java.math.BigDecimal;

public record ValidatedRow(
        int rowNumber,
        String sku,
        String name,
        String category,
        int quantity,
        BigDecimal unitPrice,
        int reorderLevel,
        String warehouseCode
) {
}
