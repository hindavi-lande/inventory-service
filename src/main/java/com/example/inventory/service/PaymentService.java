package com.example.inventory.service;

import com.example.inventory.config.PaymentProperties;
import com.example.inventory.dto.PaymentCreationResult;
import com.example.inventory.dto.PaymentRefundRequest;
import com.example.inventory.dto.PaymentRequest;
import com.example.inventory.dto.PaymentResponse;
import com.example.inventory.dto.WebhookResponse;
import com.example.inventory.entity.Payment;
import com.example.inventory.entity.PaymentStatus;
import com.example.inventory.entity.PaymentTransaction;
import com.example.inventory.entity.PaymentTransactionType;
import com.example.inventory.entity.WebhookEvent;
import com.example.inventory.exception.PaymentConflictException;
import com.example.inventory.exception.PaymentValidationException;
import com.example.inventory.exception.ResourceNotFoundException;
import com.example.inventory.gateway.PaymentGateway;
import com.example.inventory.gateway.PaymentGatewayResult;
import com.example.inventory.gateway.WebhookEventData;
import com.example.inventory.repository.PaymentRepository;
import com.example.inventory.repository.PaymentTransactionRepository;
import com.example.inventory.repository.WebhookEventRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
public class PaymentService {

    private final PaymentRepository paymentRepository;
    private final PaymentTransactionRepository paymentTransactionRepository;
    private final WebhookEventRepository webhookEventRepository;
    private final PaymentGateway paymentGateway;
    private final PaymentProperties paymentProperties;

    public PaymentService(PaymentRepository paymentRepository,
                          PaymentTransactionRepository paymentTransactionRepository,
                          WebhookEventRepository webhookEventRepository,
                          PaymentGateway paymentGateway,
                          PaymentProperties paymentProperties) {
        this.paymentRepository = paymentRepository;
        this.paymentTransactionRepository = paymentTransactionRepository;
        this.webhookEventRepository = webhookEventRepository;
        this.paymentGateway = paymentGateway;
        this.paymentProperties = paymentProperties;
    }

    @Transactional
    public PaymentCreationResult create(String idempotencyKey, PaymentRequest request) {
        validateCreate(idempotencyKey, request);
        String key = idempotencyKey.trim();
        String orderId = request.orderId().trim();
        String currency = request.currency().trim().toUpperCase(Locale.ROOT);
        BigDecimal amount = request.amount().setScale(2, RoundingMode.HALF_UP);

        var existing = paymentRepository.findByIdempotencyKey(key);
        if (existing.isPresent()) {
            Payment payment = existing.get();
            boolean samePayload = payment.getOrderId().equals(orderId)
                    && payment.getAmount().compareTo(amount) == 0
                    && payment.getCurrency().equals(currency);
            if (!samePayload) {
                throw new PaymentConflictException(
                        "Idempotency-Key '" + key + "' was already used with a different payment payload");
            }
            return new PaymentCreationResult(PaymentResponse.from(payment), false);
        }

        Payment payment = new Payment(orderId, amount, currency, PaymentStatus.PENDING, key);
        try {
            payment = paymentRepository.saveAndFlush(payment);
        } catch (DataIntegrityViolationException ex) {
            throw new PaymentConflictException("Idempotency-Key '" + key + "' is already in use");
        }

        PaymentGatewayResult gatewayResult = paymentGateway.createPayment(
                new PaymentGateway.CreatePaymentCommand(
                        orderId,
                        key,
                        amount,
                        currency,
                        request.description()));

        payment.setProviderReference(gatewayResult.providerReference());
        payment.setStatus(gatewayResult.status() == null ? PaymentStatus.PENDING : gatewayResult.status());
        payment = savePayment(payment);
        paymentTransactionRepository.save(new PaymentTransaction(
                payment,
                PaymentTransactionType.CHARGE,
                amount,
                payment.getStatus(),
                payment.getProviderReference(),
                null,
                "Payment created via " + paymentProperties.getProvider() + " provider"));

        return new PaymentCreationResult(PaymentResponse.from(payment), true);
    }

    @Transactional(readOnly = true)
    public PaymentResponse findById(UUID id) {
        return PaymentResponse.from(getPayment(id));
    }

    @Transactional(readOnly = true)
    public PaymentResponse findByProviderReference(String providerReference) {
        return PaymentResponse.from(getPaymentByProviderReference(providerReference));
    }

    @Transactional
    public PaymentResponse refund(UUID id, PaymentRefundRequest request) {
        Payment payment = getPayment(id);
        String reason = request == null ? null : request.reason();
        BigDecimal requestedAmount = request == null ? null : request.amount();
        PaymentStatus current = payment.getStatus();

        if (current == PaymentStatus.CAPTURED) {
            BigDecimal amount = requestedAmount == null ? payment.getAmount() : requestedAmount;
            if (amount.compareTo(payment.getAmount()) != 0) {
                throw new PaymentValidationException("amount",
                        "Refund amount must equal the full captured payment amount");
            }
            if (payment.getProviderReference() == null) {
                throw new PaymentConflictException("Payment has no provider reference to refund");
            }
            PaymentGatewayResult result = paymentGateway.refundPayment(
                    new PaymentGateway.RefundPaymentCommand(
                            payment.getProviderReference(),
                            amount,
                            payment.getCurrency(),
                            reason));
            payment.setProviderReference(result.providerReference() == null
                    ? payment.getProviderReference() : result.providerReference());
            payment.setStatus(PaymentStatus.REFUNDED);
            payment = savePayment(payment);
            paymentTransactionRepository.save(new PaymentTransaction(
                    payment,
                    PaymentTransactionType.REFUND,
                    amount,
                    PaymentStatus.REFUNDED,
                    payment.getProviderReference(),
                    null,
                    reason == null || reason.isBlank() ? "Payment refunded" : reason));
            return PaymentResponse.from(payment);
        }

        if (current == PaymentStatus.PENDING || current == PaymentStatus.AUTHORIZED) {
            if (payment.getProviderReference() == null) {
                throw new PaymentConflictException("Payment has no provider reference to cancel");
            }
            PaymentGatewayResult result = paymentGateway.cancelPayment(
                    new PaymentGateway.CancelPaymentCommand(payment.getProviderReference(), reason));
            payment.setProviderReference(result.providerReference() == null
                    ? payment.getProviderReference() : result.providerReference());
            payment.setStatus(PaymentStatus.CANCELED);
            payment = savePayment(payment);
            paymentTransactionRepository.save(new PaymentTransaction(
                    payment,
                    PaymentTransactionType.CANCEL,
                    payment.getAmount(),
                    PaymentStatus.CANCELED,
                    payment.getProviderReference(),
                    null,
                    reason == null || reason.isBlank() ? "Payment canceled" : reason));
            return PaymentResponse.from(payment);
        }

        throw new PaymentConflictException(
                "Payment " + id + " cannot be refunded or canceled from status " + current);
    }

    @Transactional
    public WebhookResponse handleWebhook(String payload, HttpHeaders headers) {
        WebhookEventData event = paymentGateway.verifyWebhook(payload, headers);
        if (event.providerEventId() == null || event.providerEventId().isBlank()) {
            throw new PaymentValidationException("providerEventId", "Webhook event id is required");
        }

        if (webhookEventRepository.existsByProviderEventId(event.providerEventId())) {
            return new WebhookResponse(true, false, event.providerEventId(), null, null,
                    "Duplicate webhook event ignored");
        }

        Payment payment = getPaymentByProviderReference(event.providerReference());
        PaymentStatus target = event.status();
        boolean applied = false;

        if (target != null && canTransition(payment.getStatus(), target)) {
            payment.setStatus(target);
            payment = savePayment(payment);
            paymentTransactionRepository.save(new PaymentTransaction(
                    payment,
                    PaymentTransactionType.WEBHOOK,
                    payment.getAmount(),
                    target,
                    payment.getProviderReference(),
                    event.providerEventId(),
                    event.note() == null || event.note().isBlank() ? event.eventType() : event.note()));
            applied = true;
        }

        webhookEventRepository.saveAndFlush(
                new WebhookEvent(event.providerEventId(), event.eventType(), event.providerReference()));

        return new WebhookResponse(
                true,
                applied,
                event.providerEventId(),
                payment.getId(),
                payment.getStatus(),
                applied ? "Payment status updated to " + payment.getStatus()
                        : "Webhook event treated as a no-op");
    }

    private void validateCreate(String idempotencyKey, PaymentRequest request) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            fieldErrors.put("idempotencyKey", "Idempotency-Key header is required");
        }
        if (request == null) {
            fieldErrors.put("request", "Payment request body is required");
        } else {
            if (request.orderId() == null || request.orderId().isBlank()) {
                fieldErrors.put("orderId", "must not be blank");
            }
            if (request.amount() == null || request.amount().compareTo(BigDecimal.ZERO) <= 0) {
                fieldErrors.put("amount", "must be greater than 0");
            }
            if (request.currency() == null || request.currency().isBlank()) {
                fieldErrors.put("currency", "must not be blank");
            } else if (!paymentProperties.isSupportedCurrency(request.currency())) {
                fieldErrors.put("currency", "unsupported currency: " + request.currency());
            }
        }
        if (!fieldErrors.isEmpty()) {
            throw new PaymentValidationException(fieldErrors);
        }
    }

    private Payment savePayment(Payment payment) {
        try {
            return paymentRepository.saveAndFlush(payment);
        } catch (OptimisticLockingFailureException ex) {
            throw new PaymentConflictException("Payment was modified concurrently; please retry");
        } catch (DataIntegrityViolationException ex) {
            throw new PaymentConflictException("Payment conflicts with an existing payment record");
        }
    }

    private boolean canTransition(PaymentStatus current, PaymentStatus target) {
        if (current == null) {
            return target != PaymentStatus.PENDING;
        }
        if (current == target) {
            return false;
        }
        if (current == PaymentStatus.FAILED
                || current == PaymentStatus.CANCELED
                || current == PaymentStatus.REFUNDED) {
            return false;
        }
        return switch (target) {
            case PENDING -> false;
            case AUTHORIZED -> current == PaymentStatus.PENDING;
            case CAPTURED -> current == PaymentStatus.PENDING || current == PaymentStatus.AUTHORIZED;
            case FAILED, CANCELED -> current == PaymentStatus.PENDING || current == PaymentStatus.AUTHORIZED;
            case REFUNDED -> current == PaymentStatus.CAPTURED;
        };
    }

    private Payment getPayment(UUID id) {
        return paymentRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Payment", id));
    }

    private Payment getPaymentByProviderReference(String providerReference) {
        if (providerReference == null || providerReference.isBlank()) {
            throw new ResourceNotFoundException("Payment", String.valueOf(providerReference));
        }
        return paymentRepository.findByProviderReference(providerReference)
                .orElseThrow(() -> new ResourceNotFoundException("Payment", providerReference));
    }
}
