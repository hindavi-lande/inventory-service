package com.example.inventory.exception;

public class InsufficientStockException extends RuntimeException {

    public InsufficientStockException(UUID productId, int currentQuantity, int requestedDelta) {
        super("Insufficient stock for product " + productId + ": available " + currentQuantity
                + ", requested delta " + requestedDelta);
    }
}
