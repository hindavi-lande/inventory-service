package com.example.inventory.service;

import com.example.inventory.dto.WarehouseRequest;
import com.example.inventory.dto.WarehouseResponse;
import com.example.inventory.entity.Warehouse;
import com.example.inventory.exception.DuplicateWarehouseCodeException;
import com.example.inventory.exception.ResourceNotFoundException;
import com.example.inventory.exception.WarehouseHasStockException;
import com.example.inventory.repository.StockLevelRepository;
import com.example.inventory.repository.WarehouseRepository;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class WarehouseService {

    private final WarehouseRepository warehouseRepository;
    private final StockLevelRepository stockLevelRepository;

    public WarehouseService(WarehouseRepository warehouseRepository, StockLevelRepository stockLevelRepository) {
        this.warehouseRepository = warehouseRepository;
        this.stockLevelRepository = stockLevelRepository;
    }

    @Transactional
    public WarehouseResponse create(WarehouseRequest request) {
        if (warehouseRepository.existsByCode(request.code())) {
            throw new DuplicateWarehouseCodeException(request.code());
        }
        boolean active = request.active() == null || request.active();
        Warehouse warehouse = new Warehouse(request.code(), request.name(), request.address(), active);
        return WarehouseResponse.from(warehouseRepository.save(warehouse));
    }

    @Transactional(readOnly = true)
    public List<WarehouseResponse> findAll() {
        return warehouseRepository.findAll(Sort.by(Sort.Direction.ASC, "code")).stream()
                .map(WarehouseResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public WarehouseResponse findById(UUID id) {
        return WarehouseResponse.from(getWarehouse(id));
    }

    @Transactional
    public WarehouseResponse update(UUID id, WarehouseRequest request) {
        Warehouse warehouse = getWarehouse(id);
        if (warehouseRepository.existsByCodeAndIdNot(request.code(), id)) {
            throw new DuplicateWarehouseCodeException(request.code());
        }
        warehouse.setCode(request.code());
        warehouse.setName(request.name());
        warehouse.setAddress(request.address());
        if (request.active() != null) {
            warehouse.setActive(request.active());
        }
        return WarehouseResponse.from(warehouseRepository.saveAndFlush(warehouse));
    }

    @Transactional
    public void delete(UUID id) {
        Warehouse warehouse = getWarehouse(id);
        if (stockLevelRepository.existsByWarehouseId(id)) {
            throw new WarehouseHasStockException(id);
        }
        warehouseRepository.delete(warehouse);
    }

    private Warehouse getWarehouse(UUID id) {
        return warehouseRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Warehouse", id));
    }
}
