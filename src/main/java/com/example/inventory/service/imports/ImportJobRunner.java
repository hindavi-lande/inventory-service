package com.example.inventory.service.imports;

import java.util.UUID;

public interface ImportJobRunner {

    void submit(UUID jobId);
}
