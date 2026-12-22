package com.example.inventory.service;

import com.example.inventory.dto.ReservationRequest;
import com.example.inventory.dto.ReservationResponse;
import com.example.inventory.entity.IdempotencyRecord;
import com.example.inventory.exception.IdempotencyConflictException;
import com.example.inventory.repository.IdempotencyRecordRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;
import java.util.TreeMap;

@Service
public class IdempotencyService {

    private final IdempotencyRecordRepository idempotencyRecordRepository;
    private final ObjectMapper objectMapper;

    public IdempotencyService(IdempotencyRecordRepository idempotencyRecordRepository,
                              ObjectMapper objectMapper) {
        this.idempotencyRecordRepository = idempotencyRecordRepository;
        this.objectMapper = objectMapper;
    }

    public String hashPayload(ReservationRequest request) {
        TreeMap<String, Object> canonical = new TreeMap<>();
        canonical.put("productId", request.productId().toString());
        canonical.put("warehouseId", request.warehouseId());
        canonical.put("quantity", request.quantity());
        canonical.put("ttlSeconds", request.ttlSeconds());
        canonical.put("reference", request.reference());
        try {
            String json = objectMapper.writeValueAsString(canonical);
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(json.getBytes(StandardCharsets.UTF_8)));
        } catch (JsonProcessingException | NoSuchAlgorithmException e) {
            throw new IllegalStateException("Unable to hash idempotent request payload", e);
        }
    }

    public Optional<IdempotencyRecord> find(String key) {
        return idempotencyRecordRepository.findById(key);
    }

    public ReservationResponse resolveReplay(IdempotencyRecord record, String requestHash) {
        if (!record.getPayloadHash().equals(requestHash)) {
            throw new IdempotencyConflictException(record.getKey());
        }
        try {
            return objectMapper.readValue(record.getResponseBody(), ReservationResponse.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Unable to deserialize stored idempotency response", e);
        }
    }

    public IdempotencyRecord claimKey(String key, String payloadHash) {
        return idempotencyRecordRepository.saveAndFlush(
                new IdempotencyRecord(key, payloadHash, 0, ""));
    }

    public void completeRecord(IdempotencyRecord record, ReservationResponse response) {
        try {
            record.complete(201, objectMapper.writeValueAsString(response));
            // The record may have been detached by a prior bulk update clearing the
            // persistence context, so merge it explicitly before commit.
            idempotencyRecordRepository.saveAndFlush(record);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Unable to serialize idempotent response", e);
        }
    }
}
