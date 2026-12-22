package com.example.inventory.bootstrap;

import com.example.inventory.entity.Warehouse;
import com.example.inventory.repository.WarehouseRepository;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class DefaultWarehouseSeeder implements ApplicationRunner {

    public static final String DEFAULT_CODE = "DEFAULT";
    public static final String DEFAULT_NAME = "Default Warehouse";

    private final WarehouseRepository warehouseRepository;

    public DefaultWarehouseSeeder(WarehouseRepository warehouseRepository) {
        this.warehouseRepository = warehouseRepository;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (warehouseRepository.findByCode(DEFAULT_CODE).isEmpty()) {
            warehouseRepository.save(new Warehouse(DEFAULT_CODE, DEFAULT_NAME));
        }
    }
}
