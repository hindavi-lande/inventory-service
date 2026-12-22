package com.example.inventory.scheduler;

import com.example.inventory.service.ReservationExpiryService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "inventory.reservations.expiry.enabled", havingValue = "true", matchIfMissing = false)
public class ReservationExpiryScheduler {

    private final ReservationExpiryService reservationExpiryService;

    public ReservationExpiryScheduler(ReservationExpiryService reservationExpiryService) {
        this.reservationExpiryService = reservationExpiryService;
    }

    @Scheduled(
            fixedDelayString = "${inventory.reservations.expiry.interval-ms:30000}",
            initialDelayString = "${inventory.reservations.expiry.initial-delay-ms:30000}")
    public void expireDueReservations() {
        reservationExpiryService.expireDueReservations();
    }
}
