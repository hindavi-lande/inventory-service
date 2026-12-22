package com.example.inventory.repository;

import com.example.inventory.dto.StockExportRow;
import com.example.inventory.entity.StockLevel;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface StockLevelRepository extends JpaRepository<StockLevel, UUID> {

    Optional<StockLevel> findByWarehouseIdAndProductId(UUID warehouseId, UUID productId);

    List<StockLevel> findByProductId(UUID productId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from StockLevel s where s.warehouse.id = :warehouseId and s.product.id = :productId")
    Optional<StockLevel> findForUpdate(@Param("warehouseId") UUID warehouseId, @Param("productId") UUID productId);

    @Modifying
    @Query("delete from StockLevel s where s.product.id = :productId")
    void deleteByProductId(@Param("productId") UUID productId);

    @Query("select new com.example.inventory.dto.StockExportRow(p.sku, p.name, p.category, w.code, "
            + "s.quantityOnHand, s.quantityReserved, p.unitPrice, p.reorderLevel) "
            + "from StockLevel s join s.product p join s.warehouse w "
            + "where p.sku > :afterSku or (p.sku = :afterSku and w.code > :afterWarehouseCode) "
            + "order by p.sku asc, w.code asc")
    List<StockExportRow> findExportBatchAfterSku(@Param("afterSku") String afterSku,
                                                 @Param("afterWarehouseCode") String afterWarehouseCode,
                                                 Pageable pageable);

    @Query("select new com.example.inventory.dto.StockExportRow(p.sku, p.name, p.category, w.code, "
            + "s.quantityOnHand, s.quantityReserved, p.unitPrice, p.reorderLevel) "
            + "from StockLevel s join s.product p join s.warehouse w "
            + "where upper(w.code) = :warehouseCode "
            + "and (p.sku > :afterSku or (p.sku = :afterSku and w.code > :afterWarehouseCode)) "
            + "order by p.sku asc, w.code asc")
    List<StockExportRow> findExportBatchByWarehouseAfterSku(@Param("warehouseCode") String warehouseCode,
                                                            @Param("afterSku") String afterSku,
                                                            @Param("afterWarehouseCode") String afterWarehouseCode,
                                                            Pageable pageable);
}
