package com.example.inventory.service;

import com.example.inventory.bootstrap.DefaultWarehouseSeeder;
import com.example.inventory.dto.ProductRequest;
import com.example.inventory.dto.ProductResponse;
import com.example.inventory.entity.LedgerEntryType;
import com.example.inventory.entity.Product;
import com.example.inventory.entity.StockLedgerEntry;
import com.example.inventory.entity.StockLevel;
import com.example.inventory.entity.Warehouse;
import com.example.inventory.exception.DuplicateSkuException;
import com.example.inventory.exception.ResourceNotFoundException;
import com.example.inventory.repository.ProductRepository;
import com.example.inventory.repository.StockLedgerEntryRepository;
import com.example.inventory.repository.StockLevelRepository;
import com.example.inventory.repository.WarehouseRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class ProductService {

    private final ProductRepository productRepository;
    private final WarehouseRepository warehouseRepository;
    private final StockLevelRepository stockLevelRepository;
    private final StockLedgerEntryRepository ledgerRepository;

    public ProductService(ProductRepository productRepository,
                          WarehouseRepository warehouseRepository,
                          StockLevelRepository stockLevelRepository,
                          StockLedgerEntryRepository ledgerRepository) {
        this.productRepository = productRepository;
        this.warehouseRepository = warehouseRepository;
        this.stockLevelRepository = stockLevelRepository;
        this.ledgerRepository = ledgerRepository;
    }

    @Transactional
    public ProductResponse create(ProductRequest request) {
        if (productRepository.existsBySku(request.sku())) {
            throw new DuplicateSkuException(request.sku());
        }
        Product product = new Product(
                request.sku(),
                request.name(),
                request.category(),
                request.quantityInStock(),
                request.unitPrice(),
                request.reorderLevel()
        );
        Product saved = productRepository.save(product);

        Warehouse warehouse = getOrCreateDefaultWarehouse();
        stockLevelRepository.save(new StockLevel(warehouse, saved, request.quantityInStock(), 0));
        if (request.quantityInStock() > 0) {
            ledgerRepository.save(new StockLedgerEntry(
                    saved, warehouse, LedgerEntryType.OPENING,
                    request.quantityInStock(), request.quantityInStock(), "Product created", null));
        }
        return ProductResponse.from(saved);
    }

    @Transactional(readOnly = true)
    public List<ProductResponse> findAll() {
        return productRepository.findAll().stream()
                .map(ProductResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public ProductResponse findById(UUID id) {
        return ProductResponse.from(getProduct(id));
    }

    @Transactional
    public ProductResponse update(UUID id, ProductRequest request) {
        Product product = getProduct(id);
        if (productRepository.existsBySkuAndIdNot(request.sku(), id)) {
            throw new DuplicateSkuException(request.sku());
        }
        int oldQuantity = product.getQuantityInStock();
        product.setSku(request.sku());
        product.setName(request.name());
        product.setCategory(request.category());
        product.setQuantityInStock(request.quantityInStock());
        product.setUnitPrice(request.unitPrice());
        product.setReorderLevel(request.reorderLevel());
        Product saved = productRepository.saveAndFlush(product);
        syncDefaultWarehouseStock(saved, oldQuantity, request.quantityInStock());
        return ProductResponse.from(saved);
    }

    @Transactional
    public void delete(UUID id) {
        Product product = getProduct(id);
        stockLevelRepository.deleteByProductId(id);
        ledgerRepository.deleteByProductId(id);
        productRepository.delete(product);
    }

    private void syncDefaultWarehouseStock(Product product, int oldQuantity, int newQuantity) {
        Warehouse warehouse = getOrCreateDefaultWarehouse();
        StockLevel level = stockLevelRepository.findForUpdate(warehouse.getId(), product.getId()).orElse(null);
        if (level == null) {
            stockLevelRepository.save(new StockLevel(warehouse, product, newQuantity, 0));
            if (newQuantity > 0) {
                ledgerRepository.save(new StockLedgerEntry(
                        product, warehouse, LedgerEntryType.ADJUSTMENT,
                        newQuantity, newQuantity, "Product quantity updated", null));
            }
            return;
        }
        int delta = newQuantity - oldQuantity;
        if (delta != 0) {
            int newOnHand = level.getQuantityOnHand() + delta;
            if (newOnHand < 0) {
                throw new IllegalArgumentException(
                        "Cannot reduce quantity below the stock held in the default warehouse");
            }
            level.setQuantityOnHand(newOnHand);
            stockLevelRepository.save(level);
            ledgerRepository.save(new StockLedgerEntry(
                    product, warehouse, LedgerEntryType.ADJUSTMENT,
                    delta, newOnHand, "Product quantity updated", null));
        }
    }

    private Warehouse getOrCreateDefaultWarehouse() {
        return warehouseRepository.findByCode(DefaultWarehouseSeeder.DEFAULT_CODE)
                .orElseGet(() -> warehouseRepository.save(new Warehouse(
                        DefaultWarehouseSeeder.DEFAULT_CODE, DefaultWarehouseSeeder.DEFAULT_NAME)));
    }

    private Product getProduct(UUID id) {
        return productRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Product", id));
    }
}
