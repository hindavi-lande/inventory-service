package com.example.inventory;

import com.example.inventory.dto.ReservationRequest;
import com.example.inventory.dto.ReservationResponse;
import com.example.inventory.entity.LedgerEntry;
import com.example.inventory.entity.ReservationStatus;
import com.example.inventory.entity.StockLevel;
import com.example.inventory.exception.InsufficientStockException;
import com.example.inventory.repository.IdempotencyRecordRepository;
import com.example.inventory.repository.LedgerEntryRepository;
import com.example.inventory.repository.ProductRepository;
import com.example.inventory.repository.ReservationRepository;
import com.example.inventory.repository.StockLevelRepository;
import com.example.inventory.service.ReservationExpiryService;
import com.example.inventory.service.ReservationService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "inventory.reservations.expiry.enabled=false")
@AutoConfigureMockMvc
class ReservationControllerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ReservationService reservationService;

    @Autowired
    private ReservationExpiryService reservationExpiryService;

    @Autowired
    private ReservationRepository reservationRepository;

    @Autowired
    private StockLevelRepository stockLevelRepository;

    @Autowired
    private LedgerEntryRepository ledgerEntryRepository;

    @Autowired
    private IdempotencyRecordRepository idempotencyRecordRepository;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void cleanDatabase() {
        ledgerEntryRepository.deleteAll();
        reservationRepository.deleteAll();
        idempotencyRecordRepository.deleteAll();
        stockLevelRepository.deleteAll();
        productRepository.deleteAll();
    }

    private void seedStock(UUID productId, String warehouseId, int onHand, int reserved) {
        stockLevelRepository.saveAndFlush(new StockLevel(productId, warehouseId, onHand, reserved));
    }

    private String reservationBody(UUID productId, String warehouseId, int quantity,
                                   int ttlSeconds, String reference) {
        return """
                {
                  "productId": "%s",
                  "warehouseId": "%s",
                  "quantity": %d,
                  "ttlSeconds": %d,
                  "reference": "%s"
                }
                """.formatted(productId, warehouseId, quantity, ttlSeconds, reference);
    }

    private MvcResult reserve(String idempotencyKey, String body, int expectedStatus) throws Exception {
        var request = post("/api/reservations")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
        if (idempotencyKey != null) {
            request.header("Idempotency-Key", idempotencyKey);
        }
        return mockMvc.perform(request)
                .andExpect(status().is(expectedStatus))
                .andReturn();
    }

    private String reserveAndGetId(String key, UUID productId, String warehouseId,
                                   int quantity, int ttlSeconds) throws Exception {
        MvcResult result = reserve(key, reservationBody(
                productId, warehouseId, quantity, ttlSeconds, "ref-" + key), 201);
        JsonNode node = objectMapper.readTree(result.getResponse().getContentAsString());
        return node.get("id").asText();
    }

    private void backdateExpiry(String reservationId) {
        jdbcTemplate.update(
                "update reservations set expires_at = ? where id = ?",
                Timestamp.from(Instant.now().minusSeconds(3600)),
                UUID.fromString(reservationId));
    }

    private StockLevel stock(UUID productId, String warehouseId) {
        return stockLevelRepository.findByProductIdAndWarehouseId(productId, warehouseId).orElseThrow();
    }

    @Test
    void reserveThenConfirmConvertsReservedToSoldWithOneSaleLedgerEntry() throws Exception {
        UUID productId = UUID.randomUUID();
        seedStock(productId, "WH-1", 10, 2);

        MvcResult createResult = reserve("key-confirm-1", reservationBody(
                productId, "WH-1", 3, 300, "order-1"), 201);
        JsonNode created = objectMapper.readTree(createResult.getResponse().getContentAsString());
        assertThat(created.get("status").asText()).isEqualTo("ACTIVE");
        assertThat(created.get("expiresAt").isNull()).isFalse();
        String id = created.get("id").asText();

        assertThat(stock(productId, "WH-1").getQuantityReserved()).isEqualTo(5);

        mockMvc.perform(post("/api/reservations/{id}/confirm", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"));

        StockLevel afterConfirm = stock(productId, "WH-1");
        assertThat(afterConfirm.getQuantityOnHand()).isEqualTo(7);
        assertThat(afterConfirm.getQuantityReserved()).isEqualTo(2);
        assertThat(ledgerEntryRepository.countByReservationIdAndType(
                UUID.fromString(id), LedgerEntry.TYPE_SALE)).isEqualTo(1);

        // Duplicate confirm is idempotent: 200, no extra stock movement or ledger entry.
        mockMvc.perform(post("/api/reservations/{id}/confirm", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"));
        StockLevel afterDuplicate = stock(productId, "WH-1");
        assertThat(afterDuplicate.getQuantityOnHand()).isEqualTo(7);
        assertThat(afterDuplicate.getQuantityReserved()).isEqualTo(2);
        assertThat(ledgerEntryRepository.countByReservationIdAndType(
                UUID.fromString(id), LedgerEntry.TYPE_SALE)).isEqualTo(1);

        // Releasing a confirmed reservation is invalid and includes current state.
        mockMvc.perform(post("/api/reservations/{id}/release", id))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("CONFIRMED")));
    }

    @Test
    void reserveThenReleaseFreesReservedStockIdempotently() throws Exception {
        UUID productId = UUID.randomUUID();
        seedStock(productId, "WH-1", 10, 0);

        String id = reserveAndGetId("key-release-1", productId, "WH-1", 4, 300);
        assertThat(stock(productId, "WH-1").getQuantityReserved()).isEqualTo(4);

        mockMvc.perform(post("/api/reservations/{id}/release", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RELEASED"));

        StockLevel afterRelease = stock(productId, "WH-1");
        assertThat(afterRelease.getQuantityOnHand()).isEqualTo(10);
        assertThat(afterRelease.getQuantityReserved()).isZero();

        mockMvc.perform(post("/api/reservations/{id}/release", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RELEASED"));
        assertThat(stock(productId, "WH-1").getQuantityReserved()).isZero();

        mockMvc.perform(post("/api/reservations/{id}/confirm", id))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("RELEASED")));
        assertThat(ledgerEntryRepository.countByReservationIdAndType(
                UUID.fromString(id), LedgerEntry.TYPE_SALE)).isZero();
    }

    @Test
    void idempotentReservationCreationAndValidation() throws Exception {
        UUID productId = UUID.randomUUID();
        seedStock(productId, "WH-1", 10, 0);
        String body = reservationBody(productId, "WH-1", 3, 120, "ref-1");

        MvcResult first = reserve("idem-key-1", body, 201);
        MvcResult replay = reserve("idem-key-1", body, 201);
        JsonNode firstNode = objectMapper.readTree(first.getResponse().getContentAsString());
        JsonNode replayNode = objectMapper.readTree(replay.getResponse().getContentAsString());

        assertThat(replayNode.get("id").asText()).isEqualTo(firstNode.get("id").asText());
        assertThat(replayNode.get("expiresAt").asText()).isEqualTo(firstNode.get("expiresAt").asText());
        assertThat(reservationRepository.count()).isEqualTo(1);
        assertThat(stock(productId, "WH-1").getQuantityReserved()).isEqualTo(3);

        // Same key, different payload -> 409 and no additional side effects.
        reserve("idem-key-1", reservationBody(productId, "WH-1", 4, 120, "ref-1"), 409);
        assertThat(reservationRepository.count()).isEqualTo(1);
        assertThat(stock(productId, "WH-1").getQuantityReserved()).isEqualTo(3);

        // Missing Idempotency-Key -> 400.
        reserve(null, body, 400);

        // Invalid ttl seconds -> 400 with field errors.
        mockMvc.perform(post("/api/reservations")
                        .header("Idempotency-Key", "idem-key-bad-ttl")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(reservationBody(productId, "WH-1", 1, 59, "ref")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.ttlSeconds").exists());
        mockMvc.perform(post("/api/reservations")
                        .header("Idempotency-Key", "idem-key-bad-ttl-2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(reservationBody(productId, "WH-1", 1, 86401, "ref")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.ttlSeconds").exists());

        // Insufficient available stock -> 409 and stock untouched.
        reserve("idem-key-too-much", reservationBody(productId, "WH-1", 8, 120, "ref"), 409);
        assertThat(stock(productId, "WH-1").getQuantityReserved()).isEqualTo(3);
        assertThat(reservationRepository.count()).isEqualTo(1);
    }

    @Test
    void scheduledExpiryReleaseStockAndConfirmOnExpiredIsRejected() throws Exception {
        UUID productId = UUID.randomUUID();
        seedStock(productId, "WH-1", 10, 0);
        String id = reserveAndGetId("key-expire-1", productId, "WH-1", 5, 60);
        assertThat(stock(productId, "WH-1").getQuantityReserved()).isEqualTo(5);

        // Not yet due -> manual trigger expires nothing.
        assertThat(reservationExpiryService.expireDueReservations()).isZero();

        backdateExpiry(id);
        assertThat(reservationExpiryService.expireDueReservations()).isEqualTo(1);

        mockMvc.perform(get("/api/reservations/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("EXPIRED"));
        StockLevel afterExpiry = stock(productId, "WH-1");
        assertThat(afterExpiry.getQuantityOnHand()).isEqualTo(10);
        assertThat(afterExpiry.getQuantityReserved()).isZero();

        mockMvc.perform(post("/api/reservations/{id}/confirm", id))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("EXPIRED")));
        mockMvc.perform(post("/api/reservations/{id}/release", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("EXPIRED"));
        assertThat(ledgerEntryRepository.countByReservationIdAndType(
                UUID.fromString(id), LedgerEntry.TYPE_SALE)).isZero();
    }

    @Test
    void expiryOnAccessTransitionsBeforeApplyingSemantics() throws Exception {
        UUID productId = UUID.randomUUID();
        seedStock(productId, "WH-1", 10, 0);

        String confirmTarget = reserveAndGetId("key-access-confirm", productId, "WH-1", 2, 60);
        backdateExpiry(confirmTarget);
        mockMvc.perform(post("/api/reservations/{id}/confirm", confirmTarget))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("EXPIRED")));
        assertThat(reservationRepository.findById(UUID.fromString(confirmTarget)).orElseThrow().getStatus())
                .isEqualTo(ReservationStatus.EXPIRED);
        assertThat(stock(productId, "WH-1").getQuantityReserved()).isZero();

        String releaseTarget = reserveAndGetId("key-access-release", productId, "WH-1", 3, 60);
        assertThat(stock(productId, "WH-1").getQuantityReserved()).isEqualTo(3);
        backdateExpiry(releaseTarget);
        mockMvc.perform(post("/api/reservations/{id}/release", releaseTarget))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("EXPIRED"));
        assertThat(reservationRepository.findById(UUID.fromString(releaseTarget)).orElseThrow().getStatus())
                .isEqualTo(ReservationStatus.EXPIRED);
        assertThat(stock(productId, "WH-1").getQuantityReserved()).isZero();
    }

    @Test
    void getListPaginationFiltersAndUnknownIds() throws Exception {
        UUID productId = UUID.randomUUID();
        UUID otherProductId = UUID.randomUUID();
        seedStock(productId, "WH-1", 20, 0);
        seedStock(otherProductId, "WH-1", 20, 0);

        String id1 = reserveAndGetId("key-list-1", productId, "WH-1", 1, 60);
        reserveAndGetId("key-list-2", productId, "WH-1", 1, 60);
        reserveAndGetId("key-list-3", productId, "WH-1", 1, 60);
        String otherId = reserveAndGetId("key-list-4", otherProductId, "WH-1", 1, 60);

        mockMvc.perform(get("/api/reservations/{id}", id1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id1));

        mockMvc.perform(get("/api/reservations").param("status", "ACTIVE")
                        .param("productId", productId.toString())
                        .param("page", "0").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(2));

        mockMvc.perform(get("/api/reservations").param("status", "ACTIVE")
                        .param("productId", productId.toString())
                        .param("page", "1").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1));

        // Filter excludes the other product.
        mockMvc.perform(get("/api/reservations").param("productId", productId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3));
        mockMvc.perform(get("/api/reservations").param("productId", otherProductId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(otherId));

        mockMvc.perform(get("/api/reservations").param("status", "CONFIRMED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));

        String unknown = UUID.randomUUID().toString();
        mockMvc.perform(get("/api/reservations/{id}", unknown)).andExpect(status().isNotFound());
        mockMvc.perform(post("/api/reservations/{id}/confirm", unknown)).andExpect(status().isNotFound());
        mockMvc.perform(post("/api/reservations/{id}/release", unknown)).andExpect(status().isNotFound());
    }

    @Test
    void concurrentConfirmsProduceOneLedgerEntryAndStableStock() throws Exception {
        UUID productId = UUID.randomUUID();
        seedStock(productId, "WH-1", 20, 0);
        String id = reserveAndGetId("key-concurrent-confirm", productId, "WH-1", 3, 300);
        UUID reservationId = UUID.fromString(id);

        List<ReservationResponse> responses = runConcurrently(10,
                () -> reservationService.confirm(reservationId));

        assertThat(responses).hasSize(10);
        assertThat(responses).allMatch(r -> r.status() == ReservationStatus.CONFIRMED);
        StockLevel stock = stock(productId, "WH-1");
        assertThat(stock.getQuantityOnHand()).isEqualTo(17);
        assertThat(stock.getQuantityReserved()).isZero();
        assertThat(ledgerEntryRepository.countByReservationIdAndType(
                reservationId, LedgerEntry.TYPE_SALE)).isEqualTo(1);
    }

    @Test
    void concurrentReleasesFreeReservedStockOnce() throws Exception {
        UUID productId = UUID.randomUUID();
        seedStock(productId, "WH-1", 20, 0);
        String id = reserveAndGetId("key-concurrent-release", productId, "WH-1", 4, 300);
        UUID reservationId = UUID.fromString(id);

        List<ReservationResponse> responses = runConcurrently(10,
                () -> reservationService.release(reservationId));

        assertThat(responses).allMatch(r -> r.status() == ReservationStatus.RELEASED);
        StockLevel stock = stock(productId, "WH-1");
        assertThat(stock.getQuantityOnHand()).isEqualTo(20);
        assertThat(stock.getQuantityReserved()).isZero();
        assertThat(ledgerEntryRepository.countByReservationIdAndType(
                reservationId, LedgerEntry.TYPE_SALE)).isZero();
    }

    @Test
    void concurrentReservationsDoNotOversell() throws Exception {
        UUID productId = UUID.randomUUID();
        seedStock(productId, "WH-1", 5, 0);

        int attempts = 10;
        ExecutorService executor = Executors.newFixedThreadPool(attempts);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<ReservationResponse>> futures = new ArrayList<>();
        for (int i = 0; i < attempts; i++) {
            String key = "oversell-key-" + i;
            ReservationRequest request = new ReservationRequest(
                    productId, "WH-1", 1, 300, "ref-" + i);
            futures.add(executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return reservationService.create(key, request);
            }));
        }
        start.countDown();

        int successes = 0;
        int conflicts = 0;
        for (Future<ReservationResponse> future : futures) {
            try {
                future.get(30, TimeUnit.SECONDS);
                successes++;
            } catch (ExecutionException ex) {
                if (ex.getCause() instanceof InsufficientStockException) {
                    conflicts++;
                } else {
                    throw new AssertionError("Unexpected failure", ex.getCause());
                }
            }
        }
        executor.shutdownNow();

        assertThat(successes).isEqualTo(5);
        assertThat(conflicts).isEqualTo(5);
        assertThat(reservationRepository.count()).isEqualTo(5);
        StockLevel stock = stock(productId, "WH-1");
        assertThat(stock.getQuantityOnHand()).isEqualTo(5);
        assertThat(stock.getQuantityReserved()).isEqualTo(5);
    }

    @Test
    void concurrentDuplicateIdempotencyKeysCreateSingleReservation() throws Exception {
        UUID productId = UUID.randomUUID();
        seedStock(productId, "WH-1", 10, 0);
        ReservationRequest request = new ReservationRequest(productId, "WH-1", 3, 300, "ref-same");
        String key = "concurrent-idem-key";

        List<ReservationResponse> responses = runConcurrently(6,
                () -> reservationService.create(key, request));

        assertThat(responses).allMatch(r -> r.id().equals(responses.get(0).id()));
        assertThat(reservationRepository.count()).isEqualTo(1);
        assertThat(stock(productId, "WH-1").getQuantityReserved()).isEqualTo(3);
    }

    private <T> List<T> runConcurrently(int threads, Callable<T> action) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<T>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            futures.add(executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return action.call();
            }));
        }
        start.countDown();
        List<T> results = new ArrayList<>();
        try {
            for (Future<T> future : futures) {
                results.add(future.get(30, TimeUnit.SECONDS));
            }
        } finally {
            executor.shutdownNow();
        }
        return results;
    }
}
