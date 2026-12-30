package com.example.inventory.controller;

import com.example.inventory.dto.PaymentCreationResult;
import com.example.inventory.dto.PaymentRefundRequest;
import com.example.inventory.dto.PaymentRequest;
import com.example.inventory.dto.PaymentResponse;
import com.example.inventory.dto.WebhookResponse;
import com.example.inventory.service.PaymentService;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/payments")
public class PaymentController {

    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @PostMapping
    public ResponseEntity<PaymentResponse> create(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody PaymentRequest request) {
        PaymentCreationResult result = paymentService.create(idempotencyKey, request);
        HttpStatus status = result.created() ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(result.payment());
    }

    @GetMapping("/{id}")
    public PaymentResponse findById(@PathVariable UUID id) {
        return paymentService.findById(id);
    }

    @GetMapping("/provider/{providerReference}")
    public PaymentResponse findByProviderReference(@PathVariable String providerReference) {
        return paymentService.findByProviderReference(providerReference);
    }

    @PostMapping("/{id}/refund")
    public PaymentResponse refund(@PathVariable UUID id,
                                  @Valid @RequestBody(required = false) PaymentRefundRequest request) {
        return paymentService.refund(id, request);
    }

    @PostMapping("/webhook")
    public WebhookResponse webhook(@RequestBody String payload, @RequestHeader HttpHeaders headers) {
        return paymentService.handleWebhook(payload, headers);
    }
}
