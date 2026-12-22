package com.example.inventory.exception;

import com.example.inventory.entity.ReservationStatus;

import java.util.UUID;

public class InvalidReservationStateException extends RuntimeException {

    private final ReservationStatus currentState;

    public InvalidReservationStateException(UUID reservationId, ReservationStatus currentState, String action) {
        super("Reservation " + reservationId + " cannot be " + action + " from state " + currentState);
        this.currentState = currentState;
    }

    public ReservationStatus getCurrentState() {
        return currentState;
    }
}
