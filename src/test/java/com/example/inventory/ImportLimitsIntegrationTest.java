package com.example.inventory;

import com.example.inventory.repository.ProductRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:inventory-limits;DB_CLOSE_DELAY=-1",
        "inventory.import.sync=true",
        "inventory.import.max-file-size-bytes=1024",
        "inventory.import.max-rows=3",
        "inventory.import.max-stored-errors=1"
})
@AutoConfigureMockMvc
class ImportLimitsIntegrationTest {

    private static final String HEADER = "sku,name,category,quantity,unitPrice,reorderLevel,warehouseCode";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ProductRepository productRepository;

    private JsonNode submitAndFetchJob(String csv) throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file", "products.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8));
        MvcResult createdResult = mockMvc.perform(multipart("/api/imports").file(file))
                .andExpect(status().isAccepted())
                .andReturn();
        JsonNode created = objectMapper.readTree(createdResult.getResponse().getContentAsString());
        UUID jobId = UUID.fromString(created.get("id").asText());

        MvcResult jobResult = mockMvc.perform(get("/api/imports/{id}", jobId))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(jobResult.getResponse().getContentAsString());
    }

    @Test
    void oversizedFileFailsJobWithoutPersistingRows() throws Exception {
        StringBuilder csv = new StringBuilder(HEADER).append('\n');
        for (int i = 1; i <= 30; i++) {
            csv.append("IMP-OVR-").append(i)
                    .append(",Oversized Item ").append(i)
                    .append(",Hardware,5,1.50,1,DEFAULT\n");
        }
        assertTrue(csv.length() > 1024);

        JsonNode job = submitAndFetchJob(csv.toString());

        assertEquals("FAILED", job.get("status").asText());
        assertTrue(job.get("failureMessage").asText().toLowerCase().contains("maximum allowed size"));
        assertTrue(productRepository.findBySku("IMP-OVR-1").isEmpty());
    }

    @Test
    void rowLimitExceededFailsJobWithoutPersistingRows() throws Exception {
        String csv = HEADER + "\n"
                + "IMP-ROW-1,Row One,Hardware,1,1.00,1,DEFAULT\n"
                + "IMP-ROW-2,Row Two,Hardware,2,1.00,1,DEFAULT\n"
                + "IMP-ROW-3,Row Three,Hardware,3,1.00,1,DEFAULT\n"
                + "IMP-ROW-4,Row Four,Hardware,4,1.00,1,DEFAULT\n";

        JsonNode job = submitAndFetchJob(csv);

        assertEquals("FAILED", job.get("status").asText());
        assertTrue(job.get("failureMessage").asText().toLowerCase().contains("maximum row limit"));
        assertTrue(productRepository.findBySku("IMP-ROW-1").isEmpty());
        assertTrue(productRepository.findBySku("IMP-ROW-4").isEmpty());
    }

    @Test
    void storedErrorsAreCappedAndFlaggedAsTruncated() throws Exception {
        String csv = HEADER + "\n"
                + "IMP-CAP-1,Bad One,Hardware,-1,1.00,1,DEFAULT\n"
                + "IMP-CAP-2,Bad Two,Hardware,-2,1.00,1,DEFAULT\n";

        JsonNode job = submitAndFetchJob(csv);

        assertEquals("FAILED", job.get("status").asText());
        assertEquals(2, job.get("totalErrors").asInt());
        assertEquals(1, job.get("errors").size());
        assertTrue(job.get("errorsTruncated").asBoolean());
    }
}
