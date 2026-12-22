package com.example.inventory.service.imports;

import com.example.inventory.config.ImportProperties;
import com.example.inventory.dto.ImportJobDetailResponse;
import com.example.inventory.dto.ImportJobErrorResponse;
import com.example.inventory.dto.ImportJobResponse;
import com.example.inventory.dto.PageResponse;
import com.example.inventory.entity.ImportJob;
import com.example.inventory.entity.ImportJobError;
import com.example.inventory.entity.ImportMode;
import com.example.inventory.exception.ResourceNotFoundException;
import com.example.inventory.repository.ImportJobErrorRepository;
import com.example.inventory.repository.ImportJobRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.UUID;

@Service
public class ImportService {

    private final ImportJobRepository importJobRepository;
    private final ImportJobErrorRepository importJobErrorRepository;
    private final ImportProperties properties;

    public ImportService(ImportJobRepository importJobRepository,
                         ImportJobErrorRepository importJobErrorRepository,
                         ImportProperties properties) {
        this.importJobRepository = importJobRepository;
        this.importJobErrorRepository = importJobErrorRepository;
        this.properties = properties;
    }

    @Transactional
    public ImportJobResponse createJob(MultipartFile file, ImportMode mode, boolean dryRun, boolean allowPartial) {
        if (file == null) {
            throw new IllegalArgumentException("file is required");
        }
        Path tempPath = storeTempFile(file);
        try {
            String originalFilename = file.getOriginalFilename();
            if (originalFilename == null || originalFilename.isBlank()) {
                originalFilename = "upload.csv";
            }
            if (originalFilename.length() > 255) {
                originalFilename = originalFilename.substring(0, 255);
            }
            ImportJob job = new ImportJob(mode, dryRun, allowPartial, originalFilename, tempPath.toString());
            ImportJob saved = importJobRepository.saveAndFlush(job);
            return ImportJobResponse.from(saved);
        } catch (RuntimeException ex) {
            try {
                Files.deleteIfExists(tempPath);
            } catch (IOException ignored) {
                // best effort cleanup
            }
            throw ex;
        }
    }

    @Transactional(readOnly = true)
    public PageResponse<ImportJobResponse> listJobs(int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(1, size), 200);
        PageRequest pageRequest = PageRequest.of(safePage, safeSize,
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
        Page<ImportJob> jobs = importJobRepository.findAll(pageRequest);
        return PageResponse.from(jobs.map(ImportJobResponse::from));
    }

    @Transactional(readOnly = true)
    public ImportJobDetailResponse getJob(UUID jobId, int errorPage, int errorSize) {
        ImportJob job = importJobRepository.findById(jobId)
                .orElseThrow(() -> new ResourceNotFoundException("ImportJob", jobId));
        int safePage = Math.max(0, errorPage);
        int safeSize = Math.min(Math.max(1, errorSize), 500);
        PageRequest pageRequest = PageRequest.of(safePage, safeSize,
                Sort.by(Sort.Order.asc("rowNumber"), Sort.Order.asc("id")));
        Page<ImportJobError> errors = importJobErrorRepository.findByJobId(jobId, pageRequest);
        List<ImportJobErrorResponse> errorResponses = errors.getContent().stream()
                .map(this::toErrorResponse)
                .toList();
        return ImportJobDetailResponse.from(job, errorResponses);
    }

    @Transactional(readOnly = true)
    public PageResponse<ImportJobErrorResponse> getJobErrors(UUID jobId, int page, int size) {
        if (!importJobRepository.existsById(jobId)) {
            throw new ResourceNotFoundException("ImportJob", jobId);
        }
        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(1, size), 500);
        PageRequest pageRequest = PageRequest.of(safePage, safeSize,
                Sort.by(Sort.Order.asc("rowNumber"), Sort.Order.asc("id")));
        Page<ImportJobError> errors = importJobErrorRepository.findByJobId(jobId, pageRequest);
        return PageResponse.from(errors.map(this::toErrorResponse));
    }

    private ImportJobErrorResponse toErrorResponse(ImportJobError error) {
        return new ImportJobErrorResponse(error.getRowNumber(), error.getSku(), error.getReasonList());
    }

    private Path storeTempFile(MultipartFile file) {
        try {
            String tempDir = properties.getTempDir();
            if (tempDir == null || tempDir.isBlank()) {
                tempDir = System.getProperty("java.io.tmpdir");
            }
            Path directory = Path.of(tempDir);
            Files.createDirectories(directory);
            Path target = directory.resolve(UUID.randomUUID() + ".csv");
            try (InputStream in = file.getInputStream()) {
                Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
            }
            return target;
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed to store uploaded file", ex);
        }
    }
}
