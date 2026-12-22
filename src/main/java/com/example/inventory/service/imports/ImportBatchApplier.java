package com.example.inventory.service.imports;

import com.example.inventory.bootstrap.DefaultWarehouseSeeder;
import com.example.inventory.entity.ImportMode;
import com.example.inventory.entity.LedgerEntryType;
import com.example.inventory.entity.Product;
import com.example.inventory.entity.StockLedgerEntry;
import com.example.inventory.entity.StockLevel;
import com.example.inventory.entity.Warehouse;
import com.example.inventory.exception.DuplicateSkuException;
import com.example.inventory.repository.ProductRepository;
import com.example.inventory.repository.StockLedgerEntryRepository;
import com.example.inventory.repository.StockLevelRepository;
import com.example.inventory.repository.WarehouseRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class ImportBatchApplier {

    private final ProductRepository productRepository;
    private final WarehouseRepository warehouseRepository;
    private final StockLevelRepository stockLevelRepository;
    private final StockLedgerEntryRepository ledgerRepository;

    public ImportBatchApplier(ProductRepository productRepository,
                              WarehouseRepository warehouseRepository,
                              StockLevelRepository stockLevelRepository,
                              StockLedgerEntryRepository ledgerRepository) {
        this.productRepository = productRepository;
        this.warehouseRepository = warehouseRepository;
        this.stockLevelRepository = stockLevelRepository;
        this.ledgerRepository = ledgerRepository;
    }

    @Transactional
    public void applyBatch(List<ValidatedRow> rows, UUID jobId, ImportMode mode) {
        Map<String, Warehouse> warehouseCache = new HashMap<>();
        for (ValidatedRow row : rows) {
            String warehouseCode = row.warehouseCode();
            Warehouse warehouse = warehouseCache.get(warehouseCode);
            if (warehouse == null) {
                warehouse = resolveWarehouse(warehouseCode);
                warehouseCache.put(warehouseCode, warehouse);
            }

            Product product = productRepository.findBySku(row.sku()).orElse(null);
            if (mode == ImportMode.CREATE_ONLY) {
                if (product != null) {
                    throw new DuplicateSkuException(row.sku());
                }
                createProduct(row, warehouse, jobId);
            } else if (product == null) {
                createProduct(row, warehouse, jobId);
            } else {
                upsertExisting(row, product, warehouse, jobId);
            }
        }
    }

    private void createProduct(ValidatedRow row, Warehouse warehouse, UUID jobId) {
        Product product = new Product(
                row.sku(),
                row.name(),
                emptyToNull(row.category()),
                row.quantity(),
                row.unitPrice(),
                row.reorderLevel());
        product = productRepository.save(product);

        StockLevel level = new StockLevel(warehouse, product, row.quantity(), 0);
        stockLevelRepository.save(level);

        if (row.quantity() > 0) {
            ledgerRepository.save(new StockLedgerEntry(
                    product, warehouse, LedgerEntryType.IMPORT,
                    row.quantity(), row.quantity(), "CSV import", jobId));
        }
    }

    private void upsertExisting(ValidatedRow row, Product product, Warehouse warehouse, UUID jobId) {
        product.setName(row.name());
        product.setCategory(emptyToNull(row.category()));
        product.setUnitPrice(row.unitPrice());
        product.setReorderLevel(row.reorderLevel());

        StockLevel level = stockLevelRepository.findForUpdate(warehouse.getId(), product.getId()).orElse(null);
        if (level == null) {
            level = new StockLevel(warehouse, product, row.quantity(), 0);
            stockLevelRepository.save(level);
            if (row.quantity() > 0) {
                product.setQuantityInStock(product.getQuantityInStock() + row.quantity());
                ledgerRepository.save(new StockLedgerEntry(
                        product, warehouse, LedgerEntryType.IMPORT,
                        row.quantity(), row.quantity(), "CSV import opening stock", jobId));
            }
        } else {
            int delta = row.quantity() - level.getQuantityOnHand();
            if (delta != 0) {
                level.setQuantityOnHand(row.quantity());
                stockLevelRepository.save(level);
                product.setQuantityInStock(product.getQuantityInStock() + delta);
                ledgerRepository.save(new StockLedgerEntry(
                        product, warehouse, LedgerEntryType.CORRECTION,
                        delta, row.quantity(), "CSV import correction", jobId));
            }
        }
        productRepository.save(product);
    }

    private Warehouse resolveWarehouse(String code) {
        return warehouseRepository.findByCodeIgnoreCase(code).orElseGet(() -> {
            if (!DefaultWarehouseSeeder.DEFAULT_CODE.equals(code)) {
                throw new IllegalArgumentException("Unknown warehouse code: " + code);
            }
            return warehouseRepository.save(new Warehouse(
                    DefaultWarehouseSeeder.DEFAULT_CODE, DefaultWarehouseSeeder.DEFAULT_NAME));
        });
    }

    private String emptyToNull(String value) {
        return value == null || value.isEmpty() ? null : value;
    }
}
