package com.example.inventory.dto;

import java.util.List;

public record ImportJobErrorResponse(
        Integer rowNumber,
        String sku,
        List<String> reasons
) {
}
