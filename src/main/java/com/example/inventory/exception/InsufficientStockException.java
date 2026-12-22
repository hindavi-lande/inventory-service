package com.example.inventory.exception;

public class InsufficientStockException extends RuntimeException {

    private final int available;
    private final int requested;

    public InsufficientStockException(int available, int requested) {
        this("Insufficient stock: available=" + available + ", requested=" + requested, available, requested);
    }

    public InsufficientStockException(String message, int available, int requested) {
        super(message);
        this.available = available;
        this.requested = requested;
    }

    public int getAvailable() {
        return available;
    }

    public int getRequested() {
        return requested;
    }
}
