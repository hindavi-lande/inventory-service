package com.example.inventory.exception;

import java.util.UUID;

public class InsufficientStockException extends RuntimeException {

    public InsufficientStockException(UUID productId, int currentQuantity, int quantityDelta) {
        super("Insufficient stock for product " + productId + ": available stock is "
                + currentQuantity + ", requested delta is " + quantityDelta);
    }
}
