package com.example.inventory.repository;

import com.example.inventory.entity.LedgerEntry;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, UUID> {

    boolean existsByReservationIdAndType(UUID reservationId, String type);

    long countByReservationIdAndType(UUID reservationId, String type);

    List<LedgerEntry> findByReservationId(UUID reservationId);
}
