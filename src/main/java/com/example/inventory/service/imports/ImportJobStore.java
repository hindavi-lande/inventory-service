package com.example.inventory.service.imports;

import com.example.inventory.entity.ImportJob;
import com.example.inventory.entity.ImportJobError;
import com.example.inventory.entity.ImportJobStatus;
import com.example.inventory.repository.ImportJobErrorRepository;
import com.example.inventory.repository.ImportJobRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class ImportJobStore {

    private final ImportJobRepository importJobRepository;
    private final ImportJobErrorRepository importJobErrorRepository;

    public ImportJobStore(ImportJobRepository importJobRepository,
                          ImportJobErrorRepository importJobErrorRepository) {
        this.importJobRepository = importJobRepository;
        this.importJobErrorRepository = importJobErrorRepository;
    }

    @Transactional(readOnly = true)
    public ImportJob get(UUID jobId) {
        return importJobRepository.findById(jobId).orElse(null);
    }

    @Transactional
    public void markProcessing(UUID jobId) {
        ImportJob job = importJobRepository.findById(jobId).orElse(null);
        if (job == null) {
            return;
        }
        job.setStatus(ImportJobStatus.PROCESSING);
        job.setStartedAt(Instant.now());
        importJobRepository.save(job);
    }

    @Transactional
    public void complete(UUID jobId, ImportJobStatus status, int totalRows, int processed, int succeeded,
                         int failed, int totalErrors, boolean errorsTruncated, String failureMessage) {
        ImportJob job = importJobRepository.findById(jobId).orElse(null);
        if (job == null) {
            return;
        }
        job.setStatus(status);
        job.setTotalRows(totalRows);
        job.setProcessed(processed);
        job.setSucceeded(succeeded);
        job.setFailed(failed);
        job.setTotalErrors(totalErrors);
        job.setErrorsTruncated(errorsTruncated);
        job.setFailureMessage(failureMessage);
        job.setCompletedAt(Instant.now());
        if (job.getStartedAt() == null) {
            job.setStartedAt(job.getCreatedAt() == null ? Instant.now() : job.getCreatedAt());
        }
        importJobRepository.save(job);
    }

    @Transactional
    public void saveErrors(UUID jobId, List<RowValidationError> errors, int maxStoredErrors) {
        if (errors == null || errors.isEmpty()) {
            return;
        }
        ImportJob jobRef = importJobRepository.getReferenceById(jobId);
        int limit = Math.min(errors.size(), Math.max(0, maxStoredErrors));
        List<ImportJobError> entities = new ArrayList<>(limit);
        for (int i = 0; i < limit; i++) {
            RowValidationError error = errors.get(i);
            String sku = error.sku();
            if (sku != null && sku.length() > 128) {
                sku = sku.substring(0, 128);
            }
            entities.add(new ImportJobError(jobRef, error.rowNumber(), sku, error.reasons()));
        }
        importJobErrorRepository.saveAll(entities);
    }
}
