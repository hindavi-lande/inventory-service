package com.example.inventory.repository;

import com.example.inventory.entity.Warehouse;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface WarehouseRepository extends JpaRepository<Warehouse, UUID> {

    Optional<Warehouse> findByCode(String code);

    Optional<Warehouse> findByCodeIgnoreCase(String code);

    boolean existsByCode(String code);
}
