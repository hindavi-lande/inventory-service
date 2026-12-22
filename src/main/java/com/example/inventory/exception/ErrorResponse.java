package com.example.inventory.exception;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.Map;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ErrorResponse(
        int status,
        String error,
        String message,
        Map<String, String> fieldErrors,
        Instant timestamp,
        Integer available,
        Integer requested
) {
    public static ErrorResponse of(int status, String error, String message) {
        return new ErrorResponse(status, error, message, Map.of(), Instant.now(), null, null);
    }

    public static ErrorResponse of(int status, String error, String message, Map<String, String> fieldErrors) {
        return new ErrorResponse(status, error, message, fieldErrors, Instant.now(), null, null);
    }

    public static ErrorResponse ofInsufficientStock(int status, String error, String message,
                                                    int available, int requested) {
        return new ErrorResponse(status, error, message, Map.of(), Instant.now(), available, requested);
    }
}
