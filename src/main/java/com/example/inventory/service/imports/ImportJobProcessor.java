package com.example.inventory.service.imports;

import com.example.inventory.bootstrap.DefaultWarehouseSeeder;
import com.example.inventory.config.ImportProperties;
import com.example.inventory.entity.ImportJob;
import com.example.inventory.entity.ImportJobStatus;
import com.example.inventory.entity.ImportMode;
import com.example.inventory.entity.Warehouse;
import com.example.inventory.repository.ProductRepository;
import com.example.inventory.repository.WarehouseRepository;
import com.example.inventory.service.imports.csv.CsvFormatException;
import com.example.inventory.service.imports.csv.CsvRow;
import com.example.inventory.service.imports.csv.StreamingCsvReader;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class ImportJobProcessor {

    private static final Pattern SKU_PATTERN = Pattern.compile("^[A-Z0-9-]+$");
    private static final BigDecimal MAX_UNIT_PRICE = new BigDecimal("9999999999.99");

    private final ImportJobStore jobStore;
    private final ImportBatchApplier batchApplier;
    private final ProductRepository productRepository;
    private final WarehouseRepository warehouseRepository;
    private final ImportProperties properties;

    public ImportJobProcessor(ImportJobStore jobStore,
                              ImportBatchApplier batchApplier,
                              ProductRepository productRepository,
                              WarehouseRepository warehouseRepository,
                              ImportProperties properties) {
        this.jobStore = jobStore;
        this.batchApplier = batchApplier;
        this.productRepository = productRepository;
        this.warehouseRepository = warehouseRepository;
        this.properties = properties;
    }

    public void process(UUID jobId) {
        ImportJob job = jobStore.get(jobId);
        if (job == null) {
            return;
        }
        Path tempPath = job.getTempFilePath() == null ? null : Path.of(job.getTempFilePath());
        try {
            jobStore.markProcessing(jobId);
            processJob(job);
        } catch (Exception ex) {
            String message = rootMessage(ex);
            try {
                jobStore.complete(jobId, ImportJobStatus.FAILED, 0, 0, 0, 0, 0, false,
                        "Import failed: " + message);
            } catch (Exception ignored) {
                // best effort; the job is left in a non-terminal state only on database failure
            }
        } finally {
            if (tempPath != null) {
                try {
                    Files.deleteIfExists(tempPath);
                } catch (IOException ignored) {
                    // temp cleanup is best effort
                }
            }
        }
    }

    private void processJob(ImportJob job) throws IOException {
        UUID jobId = job.getId();
        if (job.getTempFilePath() == null) {
            jobStore.complete(jobId, ImportJobStatus.FAILED, 0, 0, 0, 0, 0, false,
                    "Uploaded file is unavailable");
            return;
        }
        Path path = Path.of(job.getTempFilePath());
        if (!Files.exists(path)) {
            jobStore.complete(jobId, ImportJobStatus.FAILED, 0, 0, 0, 0, 0, false,
                    "Uploaded file is unavailable");
            return;
        }
        long fileSize = Files.size(path);
        if (fileSize == 0) {
            jobStore.complete(jobId, ImportJobStatus.FAILED, 0, 0, 0, 0, 0, false,
                    "CSV file is empty: missing header row");
            return;
        }
        if (fileSize > properties.getMaxFileSizeBytes()) {
            jobStore.complete(jobId, ImportJobStatus.FAILED, 0, 0, 0, 0, 0, false,
                    "CSV file exceeds the maximum allowed size of " + properties.getMaxFileSizeBytes() + " bytes");
            return;
        }

        ImportMode mode = job.getMode();
        boolean dryRun = job.isDryRun();
        boolean allowPartial = job.isAllowPartial();

        Set<String> existingSkus = new HashSet<>(productRepository.findAllSkus());
        Map<String, Warehouse> warehousesByCode = new HashMap<>();
        for (Warehouse warehouse : warehouseRepository.findAll()) {
            warehousesByCode.put(warehouse.getCode().toUpperCase(Locale.ROOT), warehouse);
        }
        Set<String> knownWarehouseCodes = warehousesByCode.isEmpty()
                ? Set.of(DefaultWarehouseSeeder.DEFAULT_CODE)
                : warehousesByCode.keySet();

        List<ValidatedRow> validRows = new ArrayList<>();
        List<RowValidationError> rowErrors = new ArrayList<>();
        Map<String, Integer> seenSkus = new HashMap<>();
        int totalRows = 0;

        try (InputStream in = Files.newInputStream(path);
             StreamingCsvReader reader = new StreamingCsvReader(in, properties.getMaxFileSizeBytes())) {

            CsvRow header = reader.readRow();
            if (header == null) {
                jobStore.complete(jobId, ImportJobStatus.FAILED, 0, 0, 0, 0, 0, false,
                        "CSV file is empty: missing header row");
                return;
            }
            if (!StreamingCsvReader.EXPECTED_HEADER.equals(header.values())) {
                jobStore.complete(jobId, ImportJobStatus.FAILED, 0, 0, 0, 0, 0, false,
                        "Invalid CSV header. Expected: " + String.join(",", StreamingCsvReader.EXPECTED_HEADER)
                                + " but found: " + String.join(",", header.values()));
                return;
            }

            CsvRow row;
            while ((row = reader.readRow()) != null) {
                if (isBlankRow(row)) {
                    continue;
                }
                totalRows++;
                if (totalRows > properties.getMaxRows()) {
                    jobStore.complete(jobId, ImportJobStatus.FAILED, totalRows, totalRows, 0, 0, 0, false,
                            "CSV file exceeds the maximum row limit of " + properties.getMaxRows());
                    return;
                }
                validateRow(row, mode, existingSkus, knownWarehouseCodes, seenSkus, validRows, rowErrors);
            }
        } catch (CsvFormatException ex) {
            jobStore.complete(jobId, ImportJobStatus.FAILED, totalRows, totalRows, 0, 0, 0, false,
                    ex.getMessage());
            return;
        }

        int errorCount = rowErrors.size();
        boolean errorsTruncated = errorCount > properties.getMaxStoredErrors();
        jobStore.saveErrors(jobId, rowErrors, properties.getMaxStoredErrors());

        if (dryRun) {
            jobStore.complete(jobId, ImportJobStatus.COMPLETED, totalRows, totalRows,
                    validRows.size(), errorCount, errorCount, errorsTruncated, null);
            return;
        }

        if (errorCount > 0 && !allowPartial) {
            jobStore.complete(jobId, ImportJobStatus.FAILED, totalRows, totalRows,
                    0, errorCount, errorCount, errorsTruncated,
                    "Validation failed for " + errorCount + " row(s); no rows were imported");
            return;
        }

        if (validRows.isEmpty()) {
            if (errorCount > 0) {
                jobStore.complete(jobId, ImportJobStatus.FAILED, totalRows, totalRows,
                        0, errorCount, errorCount, errorsTruncated, "No valid rows to import");
            } else {
                jobStore.complete(jobId, ImportJobStatus.COMPLETED, totalRows, totalRows,
                        0, 0, 0, false, null);
            }
            return;
        }

        int applied = 0;
        try {
            if (allowPartial) {
                int batchSize = Math.max(1, properties.getBatchSize());
                for (int i = 0; i < validRows.size(); i += batchSize) {
                    List<ValidatedRow> batch = new ArrayList<>(
                            validRows.subList(i, Math.min(i + batchSize, validRows.size())));
                    batchApplier.applyBatch(batch, jobId, mode);
                    applied += batch.size();
                }
            } else {
                batchApplier.applyBatch(new ArrayList<>(validRows), jobId, mode);
                applied = validRows.size();
            }
        } catch (RuntimeException ex) {
            int failedRows = totalRows - applied;
            jobStore.complete(jobId, ImportJobStatus.FAILED, totalRows, applied, applied, failedRows,
                    errorCount, errorsTruncated,
                    "Import failed after applying " + applied + " row(s): " + rootMessage(ex));
            return;
        }

        ImportJobStatus status = errorCount > 0 ? ImportJobStatus.PARTIALLY_COMPLETED : ImportJobStatus.COMPLETED;
        String failureMessage = errorCount > 0
                ? "Imported " + validRows.size() + " row(s); " + errorCount + " row(s) failed validation"
                : null;
        jobStore.complete(jobId, status, totalRows, totalRows, validRows.size(), errorCount,
                errorCount, errorsTruncated, failureMessage);
    }

    private void validateRow(CsvRow row, ImportMode mode, Set<String> existingSkus,
                             Set<String> knownWarehouseCodes, Map<String, Integer> seenSkus,
                             List<ValidatedRow> validRows, List<RowValidationError> errors) {
        List<String> values = row.values();
        if (values.size() != 7) {
            String sku = values.isEmpty() ? null : truncate(values.get(0).trim(), 128);
            errors.add(new RowValidationError(row.rowNumber(), sku,
                    List.of("Expected 7 columns but found " + values.size())));
            return;
        }

        String sku = values.get(0).trim();
        String name = values.get(1).trim();
        String category = values.get(2).trim();
        String quantityValue = values.get(3).trim();
        String unitPriceValue = values.get(4).trim();
        String reorderLevelValue = values.get(5).trim();
        String warehouseValue = values.get(6).trim();

        List<String> reasons = new ArrayList<>();

        if (sku.isEmpty()) {
            reasons.add("sku is required");
        } else {
            if (sku.length() > 64) {
                reasons.add("sku must be at most 64 characters");
            }
            if (!SKU_PATTERN.matcher(sku).matches()) {
                reasons.add("sku must contain only uppercase letters, digits and hyphens");
            }
            Integer firstRow = seenSkus.get(sku);
            if (firstRow == null) {
                seenSkus.put(sku, row.rowNumber());
            } else {
                reasons.add("duplicate SKU in file (first occurrence at row " + firstRow + ")");
            }
            if (existingSkus.contains(sku) && mode == ImportMode.CREATE_ONLY) {
                reasons.add("SKU already exists");
            }
        }

        if (name.isEmpty()) {
            reasons.add("name is required");
        } else if (name.length() > 200) {
            reasons.add("name must be at most 200 characters");
        }
        if (category.length() > 100) {
            reasons.add("category must be at most 100 characters");
        }

        Integer quantity = parseRequiredInt(quantityValue, "quantity", reasons);
        if (quantity != null && quantity < 0) {
            reasons.add("quantity must be greater than or equal to 0");
            quantity = null;
        }

        BigDecimal unitPrice = parseUnitPrice(unitPriceValue, reasons);

        Integer reorderLevel = parseRequiredInt(reorderLevelValue, "reorderLevel", reasons);
        if (reorderLevel != null && reorderLevel < 0) {
            reasons.add("reorderLevel must be greater than or equal to 0");
            reorderLevel = null;
        }

        String warehouseCode = warehouseValue.isEmpty()
                ? DefaultWarehouseSeeder.DEFAULT_CODE
                : warehouseValue.toUpperCase(Locale.ROOT);
        if (!knownWarehouseCodes.contains(warehouseCode)) {
            reasons.add("unknown warehouse code '" + warehouseValue + "'");
        }

        if (reasons.isEmpty() && quantity != null && unitPrice != null && reorderLevel != null) {
            validRows.add(new ValidatedRow(
                    row.rowNumber(), sku, name, category,
                    quantity, unitPrice, reorderLevel, warehouseCode));
        } else {
            if (reasons.isEmpty()) {
                reasons.add("row is invalid");
            }
            errors.add(new RowValidationError(row.rowNumber(), truncate(sku, 128), reasons));
        }
    }

    private Integer parseRequiredInt(String value, String field, List<String> reasons) {
        if (value.isEmpty()) {
            reasons.add(field + " is required");
            return null;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException ex) {
            reasons.add(field + " must be an integer");
            return null;
        }
    }

    private BigDecimal parseUnitPrice(String value, List<String> reasons) {
        if (value.isEmpty()) {
            reasons.add("unitPrice is required");
            return null;
        }
        try {
            BigDecimal price = new BigDecimal(value);
            if (price.signum() < 0) {
                reasons.add("unitPrice must be greater than or equal to 0");
                return null;
            }
            if (price.stripTrailingZeros().scale() > 2) {
                reasons.add("unitPrice must have at most 2 decimal places");
                return null;
            }
            if (price.compareTo(MAX_UNIT_PRICE) > 0) {
                reasons.add("unitPrice is too large");
                return null;
            }
            return price;
        } catch (NumberFormatException ex) {
            reasons.add("unitPrice must be a number");
            return null;
        }
    }

    private boolean isBlankRow(CsvRow row) {
        return row.values().size() == 1 && row.values().get(0).trim().isEmpty();
    }

    private String truncate(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    private String rootMessage(Throwable throwable) {
        Throwable current = throwable;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        String message = current.getMessage();
        return message == null || message.isBlank() ? current.getClass().getSimpleName() : message;
    }
}
