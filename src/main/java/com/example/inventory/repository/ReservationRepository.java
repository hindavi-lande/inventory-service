package com.example.inventory.repository;

import com.example.inventory.entity.Reservation;
import com.example.inventory.entity.ReservationStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface ReservationRepository extends JpaRepository<Reservation, UUID> {

    /**
     * Conditional state transition. Returns 1 only when the row was in {@code expected}
     * and was transitioned to {@code target}; returns 0 otherwise.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Reservation r set r.status = :target, r.updatedAt = :now, r.version = r.version + 1 "
            + "where r.id = :id and r.status = :expected")
    int transitionStatus(@Param("id") UUID id,
                         @Param("expected") ReservationStatus expected,
                         @Param("target") ReservationStatus target,
                         @Param("now") Instant now);

    List<Reservation> findByStatusAndExpiresAtLessThanEqual(ReservationStatus status, Instant now);

    Page<Reservation> findByStatus(ReservationStatus status, Pageable pageable);

    Page<Reservation> findByProductId(UUID productId, Pageable pageable);

    Page<Reservation> findByStatusAndProductId(ReservationStatus status, UUID productId, Pageable pageable);
}
