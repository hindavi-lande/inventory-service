package com.example.inventory;

import com.example.inventory.config.PaymentProperties;
import com.example.inventory.entity.PaymentStatus;
import com.example.inventory.gateway.MockPaymentGateway;
import com.example.inventory.repository.PaymentRepository;
import com.example.inventory.repository.PaymentTransactionRepository;
import com.example.inventory.repository.WebhookEventRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PaymentControllerIntegrationTest {

    private static final String MOCK_SECRET = "whsec_test_mock_secret";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private PaymentTransactionRepository paymentTransactionRepository;

    @Autowired
    private WebhookEventRepository webhookEventRepository;

    @Autowired
    private PaymentProperties paymentProperties;

    @BeforeEach
    void cleanPaymentTables() {
        paymentTransactionRepository.deleteAll();
        webhookEventRepository.deleteAll();
        paymentRepository.deleteAll();
    }

    @Test
    void createPaymentReturnsCreatedAndPersistsProviderReferenceAndTransaction() throws Exception {
        String key = uniqueKey();
        MvcResult result = mockMvc.perform(post("/api/payments")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(paymentBody("order-1001", "49.99", "USD")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.orderId").value("order-1001"))
                .andExpect(jsonPath("$.amount").value(49.99))
                .andExpect(jsonPath("$.currency").value("USD"))
                .andExpect(jsonPath("$.status").value("CAPTURED"))
                .andExpect(jsonPath("$.idempotencyKey").value(key))
                .andExpect(jsonPath("$.providerReference").isNotEmpty())
                .andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.updatedAt").isNotEmpty())
                .andReturn();

        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        String id = body.get("id").asText();
        String providerReference = body.get("providerReference").asText();
        assertThat(providerReference).startsWith("mock_pi_");
        assertThat(paymentRepository.findByIdempotencyKey(key)).isPresent();
        assertThat(paymentRepository.findByProviderReference(providerReference)).isPresent();
        assertThat(paymentTransactionRepository.findByPaymentIdOrderByCreatedAtAsc(UUID.fromString(id)))
                .hasSize(1)
                .first()
                .satisfies(tx -> {
                    assertThat(tx.getType().name()).isEqualTo("CHARGE");
                    assertThat(tx.getStatus()).isEqualTo(PaymentStatus.CAPTURED);
                    assertThat(tx.getAmount()).isEqualByComparingTo(new BigDecimal("49.99"));
                });
    }

    @Test
    void idempotentRetryReturnsSamePaymentWithOkStatus() throws Exception {
        String key = uniqueKey();
        String body = paymentBody("order-1002", "25.00", "EUR");

        MvcResult first = mockMvc.perform(post("/api/payments")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode firstBody = objectMapper.readTree(first.getResponse().getContentAsString());

        MvcResult second = mockMvc.perform(post("/api/payments")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode secondBody = objectMapper.readTree(second.getResponse().getContentAsString());

        assertThat(secondBody.get("id").asText()).isEqualTo(firstBody.get("id").asText());
        assertThat(secondBody.get("providerReference").asText())
                .isEqualTo(firstBody.get("providerReference").asText());
        assertThat(paymentRepository.count()).isEqualTo(1);
    }

    @Test
    void conflictingIdempotencyKeyReturnsConflict() throws Exception {
        String key = uniqueKey();
        mockMvc.perform(post("/api/payments")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(paymentBody("order-1003", "10.00", "USD")))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/payments")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(paymentBody("order-1003", "11.00", "USD")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("Conflict"));
    }

    @Test
    void nonPositiveAmountReturnsBadRequestWithFieldError() throws Exception {
        mockMvc.perform(post("/api/payments")
                        .header("Idempotency-Key", uniqueKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(paymentBody("order-1004", "-5.00", "USD")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.fieldErrors.amount").exists());
    }

    @Test
    void unknownCurrencyReturnsBadRequestWithFieldError() throws Exception {
        mockMvc.perform(post("/api/payments")
                        .header("Idempotency-Key", uniqueKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(paymentBody("order-1005", "12.00", "ZZZ")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.fieldErrors.currency").exists());
    }

    @Test
    void missingIdempotencyHeaderReturnsBadRequest() throws Exception {
        mockMvc.perform(post("/api/payments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(paymentBody("order-1006", "12.00", "USD")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.fieldErrors.idempotencyKey").exists());
    }

    @Test
    void retrievePaymentByIdAndProviderReference() throws Exception {
        MvcResult created = createPayment("order-1007", "30.00", "GBP");
        JsonNode payment = objectMapper.readTree(created.getResponse().getContentAsString());
        String id = payment.get("id").asText();
        String providerReference = payment.get("providerReference").asText();

        mockMvc.perform(get("/api/payments/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.providerReference").value(providerReference));

        mockMvc.perform(get("/api/payments/provider/{providerReference}", providerReference))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.status").value("CAPTURED"));
    }

    @Test
    void unknownPaymentReturnsNotFound() throws Exception {
        mockMvc.perform(get("/api/payments/{id}", UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));

        mockMvc.perform(get("/api/payments/provider/{providerReference}", "mock_pi_unknown"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void refundCapturedPaymentSucceedsAndRepeatedRefundConflicts() throws Exception {
        String id = objectMapper.readTree(createPayment("order-1008", "19.99", "CAD")
                .getResponse().getContentAsString()).get("id").asText();

        mockMvc.perform(post("/api/payments/{id}/refund", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reason": "customer request"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUNDED"));

        mockMvc.perform(get("/api/payments/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUNDED"));

        mockMvc.perform(post("/api/payments/{id}/refund", id))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    void refundOnAuthorizedPaymentCancelsIt() throws Exception {
        PaymentStatus original = paymentProperties.getMock().getInitialStatus();
        paymentProperties.getMock().setInitialStatus(PaymentStatus.AUTHORIZED);
        try {
            MvcResult created = createPayment("order-1009", "22.00", "AUD");
            JsonNode payment = objectMapper.readTree(created.getResponse().getContentAsString());
            assertThat(payment.get("status").asText()).isEqualTo("AUTHORIZED");
            String id = payment.get("id").asText();

            mockMvc.perform(post("/api/payments/{id}/refund", id)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"reason": "order canceled"}
                                    """))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("CANCELED"));
        } finally {
            paymentProperties.getMock().setInitialStatus(original);
        }
    }

    @Test
    void validWebhookSignatureUpdatesStatusAndDuplicateEventIsNoOp() throws Exception {
        PaymentStatus original = paymentProperties.getMock().getInitialStatus();
        paymentProperties.getMock().setInitialStatus(PaymentStatus.PENDING);
        try {
            MvcResult created = createPayment("order-1010", "55.00", "INR");
            JsonNode payment = objectMapper.readTree(created.getResponse().getContentAsString());
            String id = payment.get("id").asText();
            String providerReference = payment.get("providerReference").asText();
            assertThat(payment.get("status").asText()).isEqualTo("PENDING");

            String eventId = "evt_" + UUID.randomUUID();
            String payload = """
                    {
                      "id": "%s",
                      "type": "payment_intent.succeeded",
                      "data": {
                        "providerReference": "%s",
                        "note": "captured by mock provider"
                      }
                    }
                    """.formatted(eventId, providerReference);

            mockMvc.perform(post("/api/payments/webhook")
                            .contentType(MediaType.APPLICATION_JSON)
                            .header("X-Mock-Signature", MockPaymentGateway.sign(payload, MOCK_SECRET))
                            .content(payload))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.received").value(true))
                    .andExpect(jsonPath("$.processed").value(true))
                    .andExpect(jsonPath("$.status").value("CAPTURED"));

            mockMvc.perform(get("/api/payments/{id}", id))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("CAPTURED"));

            mockMvc.perform(post("/api/payments/webhook")
                            .contentType(MediaType.APPLICATION_JSON)
                            .header("X-Mock-Signature", MockPaymentGateway.sign(payload, MOCK_SECRET))
                            .content(payload))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.processed").value(false));

            String stalePayload = """
                    {
                      "id": "evt_%s",
                      "type": "payment_intent.amount_capturable_updated",
                      "data": {
                        "providerReference": "%s",
                        "status": "AUTHORIZED"
                      }
                    }
                    """.formatted(UUID.randomUUID(), providerReference);

            mockMvc.perform(post("/api/payments/webhook")
                            .contentType(MediaType.APPLICATION_JSON)
                            .header("X-Mock-Signature", MockPaymentGateway.sign(stalePayload, MOCK_SECRET))
                            .content(stalePayload))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.processed").value(false))
                    .andExpect(jsonPath("$.status").value("CAPTURED"));

            mockMvc.perform(get("/api/payments/{id}", id))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("CAPTURED"));
        } finally {
            paymentProperties.getMock().setInitialStatus(original);
        }
    }

    @Test
    void invalidWebhookSignatureReturnsBadRequest() throws Exception {
        String payload = """
                {
                  "id": "evt_%s",
                  "type": "payment_intent.succeeded",
                  "data": {
                    "providerReference": "mock_pi_whatever",
                    "status": "CAPTURED"
                  }
                }
                """.formatted(UUID.randomUUID());

        mockMvc.perform(post("/api/payments/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Mock-Signature", MockPaymentGateway.sign(payload, "wrong-secret"))
                        .content(payload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message").exists());
    }

    private MvcResult createPayment(String orderId, String amount, String currency) throws Exception {
        return mockMvc.perform(post("/api/payments")
                        .header("Idempotency-Key", uniqueKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(paymentBody(orderId, amount, currency)))
                .andExpect(status().isCreated())
                .andReturn();
    }

    private static String paymentBody(String orderId, String amount, String currency) {
        return """
                {
                  "orderId": "%s",
                  "amount": %s,
                  "currency": "%s",
                  "description": "Integration test payment"
                }
                """.formatted(orderId, amount, currency);
    }

    private static String uniqueKey() {
        return "idem-" + UUID.randomUUID();
    }
}
