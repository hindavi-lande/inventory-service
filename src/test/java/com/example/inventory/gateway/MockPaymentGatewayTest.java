package com.example.inventory.gateway;

import com.example.inventory.config.PaymentProperties;
import com.example.inventory.entity.PaymentStatus;
import com.example.inventory.exception.InvalidWebhookSignatureException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MockPaymentGatewayTest {

    private static final String SECRET = "whsec_unit_test_secret";

    private PaymentProperties properties;
    private MockPaymentGateway gateway;

    @BeforeEach
    void setUp() {
        properties = new PaymentProperties();
        properties.getMock().setWebhookSecret(SECRET);
        properties.getMock().setInitialStatus(PaymentStatus.AUTHORIZED);
        gateway = new MockPaymentGateway(properties, new ObjectMapper());
    }

    @Test
    void createPaymentIsDeterministicAndUsesConfiguredInitialStatus() {
        PaymentGateway.CreatePaymentCommand command = new PaymentGateway.CreatePaymentCommand(
                "order-1", "idem-1", new BigDecimal("12.50"), "USD", "desc");

        PaymentGatewayResult first = gateway.createPayment(command);
        PaymentGatewayResult second = gateway.createPayment(command);
        PaymentGatewayResult different = gateway.createPayment(
                new PaymentGateway.CreatePaymentCommand(
                        "order-2", "idem-2", new BigDecimal("12.50"), "USD", "desc"));

        assertThat(first.providerReference()).isEqualTo(second.providerReference());
        assertThat(first.providerReference()).startsWith("mock_pi_");
        assertThat(first.status()).isEqualTo(PaymentStatus.AUTHORIZED);
        assertThat(different.providerReference()).isNotEqualTo(first.providerReference());
    }

    @Test
    void refundAndCancelReturnTerminalStatuses() {
        PaymentGatewayResult refund = gateway.refundPayment(
                new PaymentGateway.RefundPaymentCommand("mock_pi_ref", new BigDecimal("5.00"), "USD", "reason"));
        PaymentGatewayResult cancel = gateway.cancelPayment(
                new PaymentGateway.CancelPaymentCommand("mock_pi_ref", "reason"));

        assertThat(refund.status()).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(cancel.status()).isEqualTo(PaymentStatus.CANCELED);
    }

    @Test
    void validHmacSignatureIsAcceptedAndEventParsed() {
        String payload = """
                {
                  "id": "evt_123",
                  "type": "payment_intent.succeeded",
                  "data": {
                    "providerReference": "mock_pi_abc",
                    "note": "captured"
                  }
                }
                """;
        HttpHeaders headers = new HttpHeaders();
        headers.add("X-Mock-Signature", MockPaymentGateway.sign(payload, SECRET));

        WebhookEventData event = gateway.verifyWebhook(payload, headers);

        assertThat(event.providerEventId()).isEqualTo("evt_123");
        assertThat(event.eventType()).isEqualTo("payment_intent.succeeded");
        assertThat(event.providerReference()).isEqualTo("mock_pi_abc");
        assertThat(event.status()).isEqualTo(PaymentStatus.CAPTURED);
        assertThat(event.note()).isEqualTo("captured");
    }

    @Test
    void invalidSignatureIsRejected() {
        String payload = """
                {"id":"evt_123","type":"payment_intent.succeeded","data":{"providerReference":"mock_pi_abc"}}
                """;
        HttpHeaders headers = new HttpHeaders();
        headers.add("X-Mock-Signature", MockPaymentGateway.sign(payload, "different-secret"));

        assertThatThrownBy(() -> gateway.verifyWebhook(payload, headers))
                .isInstanceOf(InvalidWebhookSignatureException.class);
    }

    @Test
    void missingSignatureHeaderIsRejected() {
        String payload = """
                {"id":"evt_123","type":"payment_intent.succeeded","data":{"providerReference":"mock_pi_abc"}}
                """;

        assertThatThrownBy(() -> gateway.verifyWebhook(payload, new HttpHeaders()))
                .isInstanceOf(InvalidWebhookSignatureException.class);
        assertThatThrownBy(() -> gateway.verifyWebhook(payload, null))
                .isInstanceOf(InvalidWebhookSignatureException.class);
    }
}
