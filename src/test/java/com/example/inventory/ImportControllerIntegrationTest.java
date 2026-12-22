package com.example.inventory;

import com.example.inventory.entity.LedgerEntryType;
import com.example.inventory.entity.Product;
import com.example.inventory.entity.StockLedgerEntry;
import com.example.inventory.entity.StockLevel;
import com.example.inventory.entity.Warehouse;
import com.example.inventory.repository.ProductRepository;
import com.example.inventory.repository.StockLedgerEntryRepository;
import com.example.inventory.repository.StockLevelRepository;
import com.example.inventory.repository.WarehouseRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class ImportControllerIntegrationTest {

    private static final String HEADER = "sku,name,category,quantity,unitPrice,reorderLevel,warehouseCode";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private WarehouseRepository warehouseRepository;

    @Autowired
    private StockLevelRepository stockLevelRepository;

    @Autowired
    private StockLedgerEntryRepository ledgerRepository;

    private JsonNode postImport(String csv, boolean dryRun, String mode, boolean allowPartial) throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file", "products.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8));
        MockMultipartHttpServletRequestBuilder request = multipart("/api/imports").file(file);
        if (dryRun) {
            request.param("dryRun", "true");
        }
        if (mode != null) {
            request.param("mode", mode);
        }
        if (allowPartial) {
            request.param("allowPartial", "true");
        }
        MvcResult result = mockMvc.perform(request)
                .andExpect(status().isAccepted())
                .andReturn();
        String location = result.getResponse().getHeader("Location");
        assertNotNull(location);
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode getJob(UUID id) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/imports/{id}", id))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private void createProduct(String sku, int quantity) throws Exception {
        String body = """
                {
                  "sku": "%s",
                  "name": "Seeded %s",
                  "category": "Hardware",
                  "quantityInStock": %d,
                  "unitPrice": 10.00,
                  "reorderLevel": 1
                }
                """.formatted(sku, sku, quantity);
        mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated());
    }

    @Test
    void validImportCreatesProductsStockAndLedger() throws Exception {
        String csv = HEADER + "\n"
                + "IMP-VALID-1,Drill,Hardware,25,19.99,5,DEFAULT\n"
                + "IMP-VALID-2,Saw,Hardware,10,12.50,3,\n";

        JsonNode created = postImport(csv, false, null, false);
        UUID jobId = UUID.fromString(created.get("id").asText());
        assertEquals("PENDING", created.get("status").asText());

        JsonNode job = getJob(jobId);
        assertEquals("COMPLETED", job.get("status").asText());
        assertEquals(2, job.get("totalRows").asInt());
        assertEquals(2, job.get("processed").asInt());
        assertEquals(2, job.get("succeeded").asInt());
        assertEquals(0, job.get("failed").asInt());
        assertEquals(0, job.get("totalErrors").asInt());
        assertFalse(job.get("errors").elements().hasNext());

        Product product = productRepository.findBySku("IMP-VALID-1").orElseThrow();
        assertEquals(25, product.getQuantityInStock());
        Warehouse warehouse = warehouseRepository.findByCode("DEFAULT").orElseThrow();
        StockLevel level = stockLevelRepository
                .findByWarehouseIdAndProductId(warehouse.getId(), product.getId())
                .orElseThrow();
        assertEquals(25, level.getQuantityOnHand());

        List<StockLedgerEntry> entries = ledgerRepository.findByImportJobId(jobId);
        assertEquals(2, entries.size());
        assertTrue(entries.stream().allMatch(e -> e.getType() == LedgerEntryType.IMPORT));
    }

    @Test
    void createOnlyIsAllOrNothingOnRowErrors() throws Exception {
        String csv = HEADER + "\n"
                + "IMP-MIX-GOOD-1,Good One,Hardware,5,4.50,1,DEFAULT\n"
                + "IMP-MIX-BAD,-,-,-5,4.50,1,DEFAULT\n"
                + "IMP-MIX-GOOD-2,Good Two,Hardware,6,5.50,1,DEFAULT\n";

        JsonNode created = postImport(csv, false, null, false);
        UUID jobId = UUID.fromString(created.get("id").asText());
        JsonNode job = getJob(jobId);

        assertEquals("FAILED", job.get("status").asText());
        assertEquals(3, job.get("totalRows").asInt());
        assertEquals(0, job.get("succeeded").asInt());
        assertEquals(1, job.get("failed").asInt());
        assertEquals(1, job.get("totalErrors").asInt());
        assertEquals(1, job.get("errors").size());
        assertEquals(3, job.get("errors").get(0).get("rowNumber").asInt());
        assertEquals("IMP-MIX-BAD", job.get("errors").get(0).get("sku").asText());
        assertTrue(job.get("errors").get(0).get("reasons").size() > 0);

        assertTrue(productRepository.findBySku("IMP-MIX-GOOD-1").isEmpty());
        assertTrue(productRepository.findBySku("IMP-MIX-GOOD-2").isEmpty());
    }

    @Test
    void allowPartialCommitsValidRowsAndReportsInvalidRows() throws Exception {
        String csv = HEADER + "\n"
                + "IMP-PARTIAL-1,Good One,Hardware,5,4.50,1,DEFAULT\n"
                + "IMP-PARTIAL-BAD,Bad Row,Hardware,not-a-number,4.50,1,DEFAULT\n"
                + "IMP-PARTIAL-2,Good Two,Hardware,6,5.50,1,DEFAULT\n";

        JsonNode created = postImport(csv, false, null, true);
        UUID jobId = UUID.fromString(created.get("id").asText());
        JsonNode job = getJob(jobId);

        assertEquals("PARTIALLY_COMPLETED", job.get("status").asText());
        assertEquals(3, job.get("totalRows").asInt());
        assertEquals(2, job.get("succeeded").asInt());
        assertEquals(1, job.get("failed").asInt());
        assertEquals(1, job.get("errors").size());

        assertTrue(productRepository.findBySku("IMP-PARTIAL-1").isPresent());
        assertTrue(productRepository.findBySku("IMP-PARTIAL-2").isPresent());
        assertTrue(productRepository.findBySku("IMP-PARTIAL-BAD").isEmpty());
    }

    @Test
    void dryRunValidatesWithoutPersistingProducts() throws Exception {
        String csv = HEADER + "\n"
                + "IMP-DRY-1,Dry Run,Hardware,5,4.50,1,DEFAULT\n"
                + "IMP-DRY-BAD,Dry Run Bad,Hardware,-1,4.50,1,DEFAULT\n";

        JsonNode created = postImport(csv, true, null, false);
        UUID jobId = UUID.fromString(created.get("id").asText());
        JsonNode job = getJob(jobId);

        assertEquals("COMPLETED", job.get("status").asText());
        assertTrue(job.get("dryRun").asBoolean());
        assertEquals(2, job.get("totalRows").asInt());
        assertEquals(1, job.get("succeeded").asInt());
        assertEquals(1, job.get("failed").asInt());
        assertEquals(1, job.get("errors").size());

        assertTrue(productRepository.findBySku("IMP-DRY-1").isEmpty());
        assertTrue(ledgerRepository.findByImportJobId(jobId).isEmpty());
    }

    @Test
    void upsertUpdatesStockAndRecordsCorrectionOnlyWhenQuantityChanges() throws Exception {
        createProduct("IMP-UPS-1", 10);

        String updateCsv = HEADER + "\n"
                + "IMP-UPS-1,Updated Drill,Hardware,15,6.50,2,DEFAULT\n";
        JsonNode first = postImport(updateCsv, false, "UPSERT", false);
        UUID firstJobId = UUID.fromString(first.get("id").asText());
        JsonNode firstJob = getJob(firstJobId);
        assertEquals("COMPLETED", firstJob.get("status").asText());
        assertEquals(1, firstJob.get("succeeded").asInt());

        Product product = productRepository.findBySku("IMP-UPS-1").orElseThrow();
        assertEquals("Updated Drill", product.getName());
        assertEquals(15, product.getQuantityInStock());

        List<StockLedgerEntry> correctionEntries = ledgerRepository.findByImportJobId(firstJobId);
        assertEquals(1, correctionEntries.size());
        assertEquals(LedgerEntryType.CORRECTION, correctionEntries.get(0).getType());
        assertEquals(5, correctionEntries.get(0).getQuantityDelta());

        String sameQuantityCsv = HEADER + "\n"
                + "IMP-UPS-1,Updated Again,Hardware,15,6.75,2,DEFAULT\n";
        JsonNode second = postImport(sameQuantityCsv, false, "UPSERT", false);
        UUID secondJobId = UUID.fromString(second.get("id").asText());
        JsonNode secondJob = getJob(secondJobId);
        assertEquals("COMPLETED", secondJob.get("status").asText());
        assertTrue(ledgerRepository.findByImportJobId(secondJobId).isEmpty());
        assertEquals("Updated Again", productRepository.findBySku("IMP-UPS-1").orElseThrow().getName());
    }

    @Test
    void duplicateSkuWithinFileIsRowError() throws Exception {
        String csv = HEADER + "\n"
                + "IMP-DUP-1,First,Hardware,5,4.50,1,DEFAULT\n"
                + "IMP-DUP-1,Second,Hardware,7,4.50,1,DEFAULT\n";

        JsonNode created = postImport(csv, false, null, false);
        UUID jobId = UUID.fromString(created.get("id").asText());
        JsonNode job = getJob(jobId);

        assertEquals("FAILED", job.get("status").asText());
        assertEquals(1, job.get("failed").asInt());
        assertEquals("IMP-DUP-1", job.get("errors").get(0).get("sku").asText());
        String reasons = job.get("errors").get(0).get("reasons").toString();
        assertTrue(reasons.toLowerCase().contains("duplicate"));
        assertTrue(productRepository.findBySku("IMP-DUP-1").isEmpty());
    }

    @Test
    void existingSkuAndUnknownWarehouseAreReported() throws Exception {
        createProduct("IMP-EXIST-1", 3);
        String csv = HEADER + "\n"
                + "IMP-EXIST-1,Existing,Hardware,5,4.50,1,DEFAULT\n"
                + "IMP-NOWH-1,No Warehouse,Hardware,5,4.50,1,UNKNOWN\n";

        JsonNode created = postImport(csv, false, "CREATE_ONLY", false);
        UUID jobId = UUID.fromString(created.get("id").asText());
        JsonNode job = getJob(jobId);

        assertEquals("FAILED", job.get("status").asText());
        assertEquals(2, job.get("failed").asInt());
        assertEquals(2, job.get("errors").size());
        String allReasons = job.get("errors").toString().toLowerCase();
        assertTrue(allReasons.contains("already exists"));
        assertTrue(allReasons.contains("unknown warehouse"));
    }

    @Test
    void malformedQuotingFailsJobWithoutPartialWrites() throws Exception {
        String csv = HEADER + "\n"
                + "IMP-MAL-1,Valid Row,Hardware,5,4.50,1,DEFAULT\n"
                + "IMP-MAL-2,\"Unterminated quote,Hardware,5,4.50,1,DEFAULT\n";

        JsonNode created = postImport(csv, false, null, false);
        UUID jobId = UUID.fromString(created.get("id").asText());
        JsonNode job = getJob(jobId);

        assertEquals("FAILED", job.get("status").asText());
        assertTrue(job.get("failureMessage").asText().toLowerCase().contains("malformed"));
        assertTrue(productRepository.findBySku("IMP-MAL-1").isEmpty());
    }

    @Test
    void bomCrlfAndQuotedFieldsAreSupported() throws Exception {
        String csv = "\uFEFF" + HEADER + "\r\n"
                + "IMP-QUOTE-1,\"Widget, \"\"Large\"\"\",Tools,7,9.99,1,DEFAULT\r\n";

        JsonNode created = postImport(csv, false, null, false);
        UUID jobId = UUID.fromString(created.get("id").asText());
        JsonNode job = getJob(jobId);

        assertEquals("COMPLETED", job.get("status").asText());
        Product product = productRepository.findBySku("IMP-QUOTE-1").orElseThrow();
        assertEquals("Widget, \"Large\"", product.getName());
        assertEquals("Tools", product.getCategory());
        assertEquals(7, product.getQuantityInStock());
    }

    @Test
    void emptyFileAndMissingHeaderFailJob() throws Exception {
        JsonNode emptyCreated = postImport("", false, null, false);
        JsonNode emptyJob = getJob(UUID.fromString(emptyCreated.get("id").asText()));
        assertEquals("FAILED", emptyJob.get("status").asText());
        assertTrue(emptyJob.get("failureMessage").asText().toLowerCase().contains("empty"));

        JsonNode headerCreated = postImport("sku,name\nIMP-HEAD-1,Name\n", false, null, false);
        JsonNode headerJob = getJob(UUID.fromString(headerCreated.get("id").asText()));
        assertEquals("FAILED", headerJob.get("status").asText());
        assertTrue(headerJob.get("failureMessage").asText().toLowerCase().contains("header"));
        assertTrue(productRepository.findBySku("IMP-HEAD-1").isEmpty());
    }

    @Test
    void headerOnlyFileCompletesWithZeroRows() throws Exception {
        JsonNode created = postImport(HEADER + "\n", false, null, false);
        JsonNode job = getJob(UUID.fromString(created.get("id").asText()));
        assertEquals("COMPLETED", job.get("status").asText());
        assertEquals(0, job.get("totalRows").asInt());
        assertEquals(0, job.get("succeeded").asInt());
    }

    @Test
    void jobListingAndErrorPaginationWork() throws Exception {
        String csv = HEADER + "\n"
                + "IMP-PAGE-BAD-1,Bad One,Hardware,-1,1.00,1,DEFAULT\n"
                + "IMP-PAGE-BAD-2,Bad Two,Hardware,-2,1.00,1,DEFAULT\n";
        JsonNode created = postImport(csv, false, null, false);
        String id = created.get("id").asText();

        MvcResult listResult = mockMvc.perform(get("/api/imports").param("page", "0").param("size", "1"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode list = objectMapper.readTree(listResult.getResponse().getContentAsString());
        assertEquals(1, list.get("content").size());
        assertTrue(list.get("totalElements").asLong() >= 1);

        MvcResult errorResult = mockMvc.perform(get("/api/imports/{id}/errors", id)
                        .param("page", "0").param("size", "1"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode errors = objectMapper.readTree(errorResult.getResponse().getContentAsString());
        assertEquals(1, errors.get("content").size());
        assertEquals(2, errors.get("totalElements").asLong());
    }

    @Test
    void unknownJobReturnsNotFound() throws Exception {
        mockMvc.perform(get("/api/imports/{id}", UUID.randomUUID()))
                .andExpect(status().isNotFound());
    }

    @Test
    void invalidModeReturnsBadRequest() throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file", "products.csv", "text/csv", (HEADER + "\n").getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(multipart("/api/imports").file(file).param("mode", "OVERWRITE"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void largeFileStreamsAcrossMultipleImportBatches() throws Exception {
        int rowCount = 1200;
        StringBuilder csv = new StringBuilder(HEADER).append('\n');
        for (int i = 1; i <= rowCount; i++) {
            csv.append("IMP-LARGE-").append(i)
                    .append(",Large Item ").append(i)
                    .append(",Hardware,").append((i % 50) + 1)
                    .append(",1.50,1,DEFAULT\n");
        }

        JsonNode created = postImport(csv.toString(), false, "CREATE_ONLY", true);
        UUID jobId = UUID.fromString(created.get("id").asText());
        JsonNode job = getJob(jobId);

        assertEquals("COMPLETED", job.get("status").asText());
        assertEquals(rowCount, job.get("totalRows").asInt());
        assertEquals(rowCount, job.get("succeeded").asInt());
        assertEquals(0, job.get("failed").asInt());
        assertTrue(productRepository.findBySku("IMP-LARGE-1").isPresent());
        assertTrue(productRepository.findBySku("IMP-LARGE-" + rowCount).isPresent());
        assertEquals(rowCount, ledgerRepository.findByImportJobId(jobId).size());
    }
}
