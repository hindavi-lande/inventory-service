package com.example.inventory.gateway;

import com.example.inventory.config.PaymentProperties;
import com.example.inventory.entity.PaymentStatus;
import com.example.inventory.exception.InvalidWebhookSignatureException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Locale;

@Component
@ConditionalOnProperty(name = "payment.provider", havingValue = "mock")
public class MockPaymentGateway implements PaymentGateway {

    private static final String SIGNATURE_HEADER = "X-Mock-Signature";

    private final PaymentProperties properties;
    private final ObjectMapper objectMapper;

    public MockPaymentGateway(PaymentProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Override
    public PaymentGatewayResult createPayment(CreatePaymentCommand command) {
        String material = command.orderId() + "|" + command.idempotencyKey() + "|"
                + command.amount().toPlainString() + "|" + command.currency();
        String reference = "mock_pi_" + sha256Hex(material).substring(0, 24);
        PaymentStatus status = properties.getMock().getInitialStatus();
        if (status == null) {
            status = PaymentStatus.CAPTURED;
        }
        return new PaymentGatewayResult(reference, status);
    }

    @Override
    public PaymentGatewayResult refundPayment(RefundPaymentCommand command) {
        if (command.providerReference() == null || command.providerReference().isBlank()) {
            throw new IllegalArgumentException("providerReference is required for refund");
        }
        if (command.amount() != null && command.amount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("refund amount must be positive");
        }
        return new PaymentGatewayResult(command.providerReference(), PaymentStatus.REFUNDED);
    }

    @Override
    public PaymentGatewayResult cancelPayment(CancelPaymentCommand command) {
        if (command.providerReference() == null || command.providerReference().isBlank()) {
            throw new IllegalArgumentException("providerReference is required for cancel");
        }
        return new PaymentGatewayResult(command.providerReference(), PaymentStatus.CANCELED);
    }

    @Override
    public WebhookEventData verifyWebhook(String payload, HttpHeaders headers) {
        String signature = headers == null ? null : headers.getFirst(SIGNATURE_HEADER);
        if (signature == null || signature.isBlank()) {
            throw new InvalidWebhookSignatureException("Missing " + SIGNATURE_HEADER + " header");
        }
        String provided = signature.trim();
        if (provided.regionMatches(true, 0, "sha256=", 0, 7)) {
            provided = provided.substring(7);
        }
        String expected = hmacSha256Hex(payload, properties.getMock().getWebhookSecret());
        if (!MessageDigest.isEqual(
                expected.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8),
                provided.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8))) {
            throw new InvalidWebhookSignatureException("Invalid mock webhook signature");
        }
        return parseEvent(payload);
    }

    public static String sign(String payload, String secret) {
        return hmacSha256Hex(payload, secret);
    }

    private WebhookEventData parseEvent(String payload) {
        try {
            JsonNode root = objectMapper.readTree(payload);
            JsonNode data = root.path("data");
            String eventId = text(root, "id");
            String eventType = text(root, "type");
            String providerReference = firstText(data, "providerReference", "provider_reference");
            if (providerReference == null) {
                providerReference = firstText(root, "providerReference", "provider_reference");
            }
            String note = firstText(data, "note", "reason");
            if (eventId == null || eventType == null || providerReference == null) {
                throw new IllegalArgumentException(
                        "Webhook payload must include id, type and data.providerReference");
            }
            PaymentStatus status = null;
            String statusText = firstText(data, "status");
            if (statusText != null) {
                try {
                    status = PaymentStatus.valueOf(statusText.trim().toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException ex) {
                    throw new IllegalArgumentException("Unknown payment status in webhook: " + statusText);
                }
            } else {
                status = statusForEventType(eventType);
            }
            return new WebhookEventData(eventId, eventType, providerReference, status, note);
        } catch (InvalidWebhookSignatureException ex) {
            throw ex;
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalArgumentException("Malformed webhook payload", ex);
        }
    }

    private static PaymentStatus statusForEventType(String eventType) {
        return switch (eventType) {
            case "payment_intent.succeeded" -> PaymentStatus.CAPTURED;
            case "payment_intent.amount_capturable_updated" -> PaymentStatus.AUTHORIZED;
            case "payment_intent.payment_failed", "charge.failed" -> PaymentStatus.FAILED;
            case "payment_intent.canceled", "charge.canceled" -> PaymentStatus.CANCELED;
            case "payment_intent.refunded", "charge.refunded" -> PaymentStatus.REFUNDED;
            default -> null;
        };
    }

    private static String text(JsonNode node, String field) {
        if (node == null) {
            return null;
        }
        JsonNode value = node.get(field);
        if (value == null || value.isNull() || !value.isTextual()) {
            return null;
        }
        String trimmed = value.asText().trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String firstText(JsonNode node, String... fields) {
        for (String field : fields) {
            String value = text(node, field);
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private static String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("SHA-256 not available", ex);
        }
    }

    private static String hmacSha256Hex(String payload, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("HmacSHA256 not available", ex);
        }
    }
}
