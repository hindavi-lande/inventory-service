package com.example.inventory.gateway;

import com.example.inventory.entity.PaymentStatus;
import org.springframework.http.HttpHeaders;

import java.math.BigDecimal;

public interface PaymentGateway {

    PaymentGatewayResult createPayment(CreatePaymentCommand command);

    PaymentGatewayResult refundPayment(RefundPaymentCommand command);

    PaymentGatewayResult cancelPayment(CancelPaymentCommand command);

    WebhookEventData verifyWebhook(String payload, HttpHeaders headers);

    record CreatePaymentCommand(
            String orderId,
            String idempotencyKey,
            BigDecimal amount,
            String currency,
            String description
    ) {
    }

    record RefundPaymentCommand(
            String providerReference,
            BigDecimal amount,
            String currency,
            String reason
    ) {
    }

    record CancelPaymentCommand(
            String providerReference,
            String reason
    ) {
    }
}
