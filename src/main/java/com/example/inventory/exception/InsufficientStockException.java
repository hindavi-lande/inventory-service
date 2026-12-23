package com.example.inventory.exception;

public class InsufficientStockException extends RuntimeException {

    public InsufficientStockException(int requestedDelta, int availableQuantity) {
        super("Insufficient stock for adjustment of " + requestedDelta
                + ": available quantity is " + availableQuantity);
    }
}
