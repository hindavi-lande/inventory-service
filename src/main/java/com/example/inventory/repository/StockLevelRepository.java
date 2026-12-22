package com.example.inventory.repository;

import com.example.inventory.entity.StockLevel;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface StockLevelRepository extends JpaRepository<StockLevel, UUID> {

    Optional<StockLevel> findByProductIdAndWarehouseId(UUID productId, String warehouseId);

    /**
     * Atomically reserves stock only when available (onHand - reserved) >= quantity.
     * Returns the number of updated rows (0 when stock is insufficient).
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update StockLevel s set s.quantityReserved = s.quantityReserved + :quantity, "
            + "s.version = s.version + 1 "
            + "where s.productId = :productId and s.warehouseId = :warehouseId "
            + "and (s.quantityOnHand - s.quantityReserved) >= :quantity")
    int reserveStock(@Param("productId") UUID productId,
                     @Param("warehouseId") String warehouseId,
                     @Param("quantity") int quantity);

    /**
     * Atomically converts reserved stock into sold stock: decrements both onHand and reserved.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update StockLevel s set s.quantityOnHand = s.quantityOnHand - :quantity, "
            + "s.quantityReserved = s.quantityReserved - :quantity, "
            + "s.version = s.version + 1 "
            + "where s.productId = :productId and s.warehouseId = :warehouseId "
            + "and s.quantityReserved >= :quantity and s.quantityOnHand >= :quantity")
    int confirmSale(@Param("productId") UUID productId,
                    @Param("warehouseId") String warehouseId,
                    @Param("quantity") int quantity);

    /**
     * Atomically releases previously reserved stock (release or expiry).
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update StockLevel s set s.quantityReserved = s.quantityReserved - :quantity, "
            + "s.version = s.version + 1 "
            + "where s.productId = :productId and s.warehouseId = :warehouseId "
            + "and s.quantityReserved >= :quantity")
    int releaseStock(@Param("productId") UUID productId,
                     @Param("warehouseId") String warehouseId,
                     @Param("quantity") int quantity);
}
