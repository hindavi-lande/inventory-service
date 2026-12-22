package com.example.inventory.dto;

import com.example.inventory.entity.ImportJob;
import com.example.inventory.entity.ImportJobStatus;
import com.example.inventory.entity.ImportMode;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ImportJobDetailResponse(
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
        String failureMessage,
        List<ImportJobErrorResponse> errors
) {
    public static ImportJobDetailResponse from(ImportJob job, List<ImportJobErrorResponse> errors) {
        return new ImportJobDetailResponse(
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
                job.getFailureMessage(),
                errors
        );
    }
}
