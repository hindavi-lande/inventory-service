package com.example.inventory.service.imports;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Service
@ConditionalOnProperty(name = "inventory.import.sync", havingValue = "false", matchIfMissing = true)
public class AsyncImportJobRunner implements ImportJobRunner {

    private final ImportJobProcessor processor;

    public AsyncImportJobRunner(ImportJobProcessor processor) {
        this.processor = processor;
    }

    @Async("importTaskExecutor")
    @Override
    public void submit(UUID jobId) {
        processor.process(jobId);
    }
}
