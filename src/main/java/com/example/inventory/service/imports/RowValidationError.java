package com.example.inventory.service.imports;

import java.util.List;

public record RowValidationError(
        Integer rowNumber,
        String sku,
        List<String> reasons
) {
}
