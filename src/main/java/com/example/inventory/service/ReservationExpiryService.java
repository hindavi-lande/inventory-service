package com.example.inventory.service;

import com.example.inventory.entity.Reservation;
import com.example.inventory.entity.ReservationStatus;
import com.example.inventory.repository.ReservationRepository;
import com.example.inventory.repository.StockLevelRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class ReservationExpiryService {

    private final ReservationRepository reservationRepository;
    private final StockLevelRepository stockLevelRepository;
    private final Clock clock;
    private final TransactionTemplate requiresNewTransaction;

    public ReservationExpiryService(ReservationRepository reservationRepository,
                                    StockLevelRepository stockLevelRepository,
                                    Clock clock,
                                    PlatformTransactionManager transactionManager) {
        this.reservationRepository = reservationRepository;
        this.stockLevelRepository = stockLevelRepository;
        this.clock = clock;
        this.requiresNewTransaction = new TransactionTemplate(transactionManager);
        this.requiresNewTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Expires a single ACTIVE reservation in an independent transaction.
     * Returns 1 if this call performed the ACTIVE -> EXPIRED transition, 0 otherwise.
     */
    public int expireReservation(UUID reservationId) {
        Integer result = requiresNewTransaction.execute(status -> expireInTransaction(reservationId));
        return result == null ? 0 : result;
    }

    private int expireInTransaction(UUID reservationId) {
        Reservation reservation = reservationRepository.findById(reservationId).orElse(null);
        if (reservation == null) {
            return 0;
        }
        int updated = reservationRepository.transitionStatus(
                reservationId, ReservationStatus.ACTIVE, ReservationStatus.EXPIRED, clock.instant());
        if (updated == 1) {
            int stockUpdated = stockLevelRepository.releaseStock(
                    reservation.getProductId(), reservation.getWarehouseId(), reservation.getQuantity());
            if (stockUpdated != 1) {
                throw new IllegalStateException("Reserved stock missing while expiring reservation " + reservationId);
            }
        }
        return updated;
    }

    /**
     * Manual trigger used by the scheduled job and by tests/operators.
     * Scans ACTIVE reservations whose expiresAt <= now and expires each atomically.
     */
    public int expireDueReservations() {
        Instant now = clock.instant();
        List<Reservation> due = reservationRepository.findByStatusAndExpiresAtLessThanEqual(
                ReservationStatus.ACTIVE, now);
        int expired = 0;
        for (Reservation reservation : due) {
            expired += expireReservation(reservation.getId());
        }
        return expired;
    }
}
