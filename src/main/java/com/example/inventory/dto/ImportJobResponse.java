package com.example.inventory.dto;

import com.example.inventory.entity.ImportJob;
import com.example.inventory.entity.ImportJobStatus;
import com.example.inventory.entity.ImportMode;

import java.time.Instant;
import java.util.UUID;

public record ImportJobResponse(
        UUID id,
        ImportJobStatus status,
        ImportMode mode,
        boolean dryRun,
        boolean allowPartial,
        String originalFilename,
        int totalRows,
        int processed,
        int succeeded,
        int failed,
        int totalErrors,
        boolean errorsTruncated,
        Instant createdAt,
        Instant startedAt,
        Instant completedAt,
        String failureMessage
) {
    public static ImportJobResponse from(ImportJob job) {
        return new ImportJobResponse(
                job.getId(),
                job.getStatus(),
                job.getMode(),
                job.isDryRun(),
                job.isAllowPartial(),
                job.getOriginalFilename(),
                job.getTotalRows(),
                job.getProcessed(),
                job.getSucceeded(),
                job.getFailed(),
                job.getTotalErrors(),
                job.isErrorsTruncated(),
                job.getCreatedAt(),
                job.getStartedAt(),
                job.getCompletedAt(),
                job.getFailureMessage()
        );
    }
}
