package com.example.inventory.controller;

import com.example.inventory.dto.ImportJobDetailResponse;
import com.example.inventory.dto.ImportJobErrorResponse;
import com.example.inventory.dto.ImportJobResponse;
import com.example.inventory.dto.PageResponse;
import com.example.inventory.entity.ImportMode;
import com.example.inventory.service.imports.ImportJobRunner;
import com.example.inventory.service.imports.ImportService;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.net.URI;
import java.util.Locale;
import java.util.UUID;

@RestController
@RequestMapping("/api/imports")
public class ImportController {

    private final ImportService importService;
    private final ImportJobRunner importJobRunner;

    public ImportController(ImportService importService, ImportJobRunner importJobRunner) {
        this.importService = importService;
        this.importJobRunner = importJobRunner;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ImportJobResponse> create(
            @RequestPart("file") MultipartFile file,
            @RequestParam(value = "dryRun", defaultValue = "false") boolean dryRun,
            @RequestParam(value = "mode", defaultValue = "CREATE_ONLY") String mode,
            @RequestParam(value = "allowPartial", defaultValue = "false") boolean allowPartial) {
        ImportMode importMode = parseMode(mode);
        ImportJobResponse response = importService.createJob(file, importMode, dryRun, allowPartial);
        importJobRunner.submit(response.id());
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .location(URI.create("/api/imports/" + response.id()))
                .body(response);
    }

    @GetMapping
    public PageResponse<ImportJobResponse> list(
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "20") int size) {
        return importService.listJobs(page, size);
    }

    @GetMapping("/{id}")
    public ImportJobDetailResponse get(
            @PathVariable UUID id,
            @RequestParam(value = "errorPage", defaultValue = "0") int errorPage,
            @RequestParam(value = "errorSize", defaultValue = "100") int errorSize) {
        return importService.getJob(id, errorPage, errorSize);
    }

    @GetMapping("/{id}/errors")
    public PageResponse<ImportJobErrorResponse> errors(
            @PathVariable UUID id,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "100") int size) {
        return importService.getJobErrors(id, page, size);
    }

    private ImportMode parseMode(String mode) {
        if (mode == null || mode.isBlank()) {
            return ImportMode.CREATE_ONLY;
        }
        try {
            return ImportMode.valueOf(mode.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException(
                    "Invalid import mode '" + mode + "'. Supported modes: CREATE_ONLY, UPSERT");
        }
    }
}
