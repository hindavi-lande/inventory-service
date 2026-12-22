package com.example.inventory.service.imports;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Service
@ConditionalOnProperty(name = "inventory.import.sync", havingValue = "true")
public class SyncImportJobRunner implements ImportJobRunner {

    private final ImportJobProcessor processor;

    public SyncImportJobRunner(ImportJobProcessor processor) {
        this.processor = processor;
    }

    @Override
    public void submit(UUID jobId) {
        processor.process(jobId);
    }
}
