package com.example.inventory.service;

import com.example.inventory.config.ImportProperties;
import com.example.inventory.dto.StockExportRow;
import com.example.inventory.repository.StockLevelRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

@Service
public class StockExportService {

    public static final String HEADER = "sku,name,category,warehouseCode,quantityOnHand,"
            + "quantityReserved,available,unitPrice,reorderLevel";

    private final StockLevelRepository stockLevelRepository;
    private final ImportProperties properties;

    public StockExportService(StockLevelRepository stockLevelRepository, ImportProperties properties) {
        this.stockLevelRepository = stockLevelRepository;
        this.properties = properties;
    }

    public void writeStockCsv(String warehouseCode, OutputStream outputStream) throws IOException {
        BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(outputStream, StandardCharsets.UTF_8));
        writer.write(HEADER);
        writer.write("\n");

        String normalizedWarehouse = warehouseCode == null || warehouseCode.isBlank()
                ? null
                : warehouseCode.trim().toUpperCase(Locale.ROOT);
        int batchSize = Math.max(1, properties.getExportBatchSize());
        String afterSku = "";
        String afterWarehouseCode = "";

        while (true) {
            List<StockExportRow> batch = normalizedWarehouse == null
                    ? stockLevelRepository.findExportBatchAfterSku(
                            afterSku, afterWarehouseCode, PageRequest.of(0, batchSize))
                    : stockLevelRepository.findExportBatchByWarehouseAfterSku(
                            normalizedWarehouse, afterSku, afterWarehouseCode,
                            PageRequest.of(0, batchSize));
            if (batch.isEmpty()) {
                break;
            }
            for (StockExportRow row : batch) {
                writeRow(writer, row);
            }
            writer.flush();
            StockExportRow last = batch.get(batch.size() - 1);
            afterSku = last.sku();
            afterWarehouseCode = last.warehouseCode();
            if (batch.size() < batchSize) {
                break;
            }
        }
        writer.flush();
    }

    private void writeRow(BufferedWriter writer, StockExportRow row) throws IOException {
        int available = row.quantityOnHand() - row.quantityReserved();
        writer.write(escape(row.sku()));
        writer.write(',');
        writer.write(escape(row.name()));
        writer.write(',');
        writer.write(escape(row.category()));
        writer.write(',');
        writer.write(escape(row.warehouseCode()));
        writer.write(',');
        writer.write(Integer.toString(row.quantityOnHand()));
        writer.write(',');
        writer.write(Integer.toString(row.quantityReserved()));
        writer.write(',');
        writer.write(Integer.toString(available));
        writer.write(',');
        writer.write(row.unitPrice() == null ? "" : row.unitPrice().toPlainString());
        writer.write(',');
        writer.write(Integer.toString(row.reorderLevel()));
        writer.write("\n");
    }

    private String escape(String value) {
        if (value == null) {
            return "";
        }
        boolean needsQuoting = value.indexOf(',') >= 0
                || value.indexOf('"') >= 0
                || value.indexOf('\n') >= 0
                || value.indexOf('\r') >= 0;
        if (!needsQuoting) {
            return value;
        }
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }
}
