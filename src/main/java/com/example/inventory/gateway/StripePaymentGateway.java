package com.example.inventory.gateway;

import com.example.inventory.config.PaymentProperties;
import com.example.inventory.entity.PaymentStatus;
import com.example.inventory.exception.InvalidWebhookSignatureException;
import com.example.inventory.exception.PaymentProviderException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.stripe.exception.SignatureVerificationException;
import com.stripe.exception.StripeException;
import com.stripe.model.Event;
import com.stripe.model.PaymentIntent;
import com.stripe.model.Refund;
import com.stripe.model.StripeObject;
import com.stripe.net.RequestOptions;
import com.stripe.net.Webhook;
import com.stripe.param.PaymentIntentCancelParams;
import com.stripe.param.PaymentIntentCreateParams;
import com.stripe.param.RefundCreateParams;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.Set;

@Component
@ConditionalOnProperty(name = "payment.provider", havingValue = "stripe", matchIfMissing = true)
public class StripePaymentGateway implements PaymentGateway {

    private static final Set<String> TWO_DECIMAL_CURRENCIES =
            Set.of("USD", "EUR", "GBP", "INR", "CAD", "AUD");

    private final PaymentProperties properties;
    private final ObjectMapper objectMapper;

    public StripePaymentGateway(PaymentProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Override
    public PaymentGatewayResult createPayment(CreatePaymentCommand command) {
        PaymentIntentCreateParams.Builder params = PaymentIntentCreateParams.builder()
                .setAmount(toMinorUnits(command.amount(), command.currency()))
                .setCurrency(command.currency().toLowerCase(Locale.ROOT))
                .putMetadata("orderId", command.orderId())
                .putMetadata("idempotencyKey", command.idempotencyKey());
        if (command.description() != null && !command.description().isBlank()) {
            params.setDescription(command.description());
        }
        RequestOptions options = RequestOptions.builder()
                .setApiKey(apiKey())
                .setIdempotencyKey(command.idempotencyKey())
                .build();
        try {
            PaymentIntent intent = PaymentIntent.create(params.build(), options);
            return new PaymentGatewayResult(intent.getId(), mapPaymentIntentStatus(intent.getStatus()));
        } catch (StripeException ex) {
            throw new PaymentProviderException("Stripe payment creation failed: " + ex.getMessage(), ex);
        }
    }

    @Override
    public PaymentGatewayResult refundPayment(RefundPaymentCommand command) {
        RefundCreateParams.Builder params = RefundCreateParams.builder()
                .setPaymentIntent(command.providerReference());
        if (command.amount() != null) {
            params.setAmount(toMinorUnits(command.amount(), command.currency()));
        }
        if (command.reason() != null && !command.reason().isBlank()) {
            params.putMetadata("reason", command.reason());
        }
        try {
            Refund refund = Refund.create(params.build(), requestOptions());
            String refundStatus = refund.getStatus();
            if ("failed".equals(refundStatus) || "canceled".equals(refundStatus)) {
                throw new PaymentProviderException("Stripe refund did not succeed: " + refundStatus);
            }
            return new PaymentGatewayResult(command.providerReference(), PaymentStatus.REFUNDED);
        } catch (StripeException ex) {
            throw new PaymentProviderException("Stripe refund failed: " + ex.getMessage(), ex);
        }
    }

    @Override
    public PaymentGatewayResult cancelPayment(CancelPaymentCommand command) {
        try {
            PaymentIntent intent = PaymentIntent.retrieve(command.providerReference(), requestOptions());
            PaymentIntent canceled = intent.cancel(PaymentIntentCancelParams.builder().build(), requestOptions());
            return new PaymentGatewayResult(canceled.getId(), PaymentStatus.CANCELED);
        } catch (StripeException ex) {
            throw new PaymentProviderException("Stripe cancellation failed: " + ex.getMessage(), ex);
        }
    }

    @Override
    public WebhookEventData verifyWebhook(String payload, HttpHeaders headers) {
        String signature = headers == null ? null : headers.getFirst("Stripe-Signature");
        if (signature == null || signature.isBlank()) {
            throw new InvalidWebhookSignatureException("Missing Stripe-Signature header");
        }
        Event event;
        try {
            event = Webhook.constructEvent(payload, signature, webhookSecret());
        } catch (SignatureVerificationException ex) {
            throw new InvalidWebhookSignatureException("Invalid Stripe webhook signature");
        } catch (RuntimeException ex) {
            throw new InvalidWebhookSignatureException("Invalid Stripe webhook payload: " + ex.getMessage());
        }

        String eventType = event.getType();
        String providerReference = null;
        String rawStatus = null;
        try {
            String rawJson = event.getDataObjectDeserializer().getRawJson();
            JsonNode object = rawJson == null || rawJson.isBlank()
                    ? objectMapper.createObjectNode()
                    : objectMapper.readTree(rawJson);
            String objectType = object.path("object").asText("");
            if ("payment_intent".equals(objectType)) {
                providerReference = text(object, "id");
            } else {
                providerReference = text(object, "payment_intent");
            }
            rawStatus = text(object, "status");
            if (providerReference == null) {
                StripeObject dataObject = event.getData().getObject();
                if (dataObject instanceof PaymentIntent intent) {
                    providerReference = intent.getId();
                    rawStatus = intent.getStatus();
                } else if (dataObject instanceof Refund refund) {
                    providerReference = refund.getPaymentIntent();
                    rawStatus = refund.getStatus();
                }
            }
        } catch (Exception ex) {
            throw new InvalidWebhookSignatureException("Malformed Stripe webhook payload");
        }

        if (providerReference == null || providerReference.isBlank()) {
            throw new InvalidWebhookSignatureException("Stripe webhook event has no payment reference");
        }

        return new WebhookEventData(
                event.getId(),
                eventType,
                providerReference,
                mapEventStatus(eventType, rawStatus),
                eventType);
    }

    private RequestOptions requestOptions() {
        return RequestOptions.builder().setApiKey(apiKey()).build();
    }

    private String apiKey() {
        return properties.getStripe().getApiKey();
    }

    private String webhookSecret() {
        return properties.getStripe().getWebhookSecret();
    }

    private long toMinorUnits(BigDecimal amount, String currency) {
        if (amount == null) {
            throw new PaymentProviderException("Amount is required");
        }
        String normalized = currency == null ? "" : currency.trim().toUpperCase(Locale.ROOT);
        if (!TWO_DECIMAL_CURRENCIES.contains(normalized)) {
            throw new PaymentProviderException("Unsupported currency for Stripe minor-unit conversion: " + currency);
        }
        try {
            return amount.setScale(2, RoundingMode.UNNECESSARY)
                    .movePointRight(2)
                    .longValueExact();
        } catch (ArithmeticException ex) {
            throw new PaymentProviderException("Amount must have at most 2 decimal places", ex);
        }
    }

    private static PaymentStatus mapPaymentIntentStatus(String status) {
        if (status == null) {
            return PaymentStatus.PENDING;
        }
        return switch (status) {
            case "succeeded" -> PaymentStatus.CAPTURED;
            case "requires_capture" -> PaymentStatus.AUTHORIZED;
            case "canceled" -> PaymentStatus.CANCELED;
            case "requires_payment_method", "requires_confirmation", "requires_action", "processing" ->
                    PaymentStatus.PENDING;
            default -> PaymentStatus.PENDING;
        };
    }

    private static PaymentStatus mapEventStatus(String eventType, String rawStatus) {
        if (eventType == null) {
            return mapPaymentIntentStatus(rawStatus);
        }
        return switch (eventType) {
            case "payment_intent.succeeded", "charge.succeeded" -> PaymentStatus.CAPTURED;
            case "payment_intent.amount_capturable_updated" -> PaymentStatus.AUTHORIZED;
            case "payment_intent.payment_failed", "charge.failed" -> PaymentStatus.FAILED;
            case "payment_intent.canceled", "charge.canceled" -> PaymentStatus.CANCELED;
            case "charge.refunded", "payment_intent.refunded", "refund.created", "charge.refund.updated" ->
                    PaymentStatus.REFUNDED;
            case "payment_intent.requires_payment_method", "payment_intent.requires_confirmation",
                 "payment_intent.requires_action", "payment_intent.processing" -> PaymentStatus.PENDING;
            default -> mapPaymentIntentStatus(rawStatus);
        };
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull() || !value.isTextual()) {
            return null;
        }
        String trimmed = value.asText().trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
