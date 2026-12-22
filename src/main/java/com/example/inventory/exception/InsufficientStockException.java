package com.example.inventory.exception;

import java.util.UUID;

public class InsufficientStockException extends RuntimeException {

    public InsufficientStockException(UUID productId, String warehouseId, int requested, int available) {
        super("Insufficient stock for product " + productId + " in warehouse " + warehouseId
                + ": requested " + requested + ", available " + available);
    }
}
