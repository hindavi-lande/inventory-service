package com.example.inventory.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "webhook_events")
public class WebhookEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, unique = true, length = 255)
    private String providerEventId;

    @Column(nullable = false, length = 128)
    private String eventType;

    @Column(length = 255)
    private String providerReference;

    @Column(nullable = false)
    private Instant processedAt;

    protected WebhookEvent() {
    }

    public WebhookEvent(String providerEventId, String eventType, String providerReference) {
        this.providerEventId = providerEventId;
        this.eventType = eventType;
        this.providerReference = providerReference;
    }

    @PrePersist
    void onCreate() {
        if (this.processedAt == null) {
            this.processedAt = Instant.now();
        }
    }

    public UUID getId() {
        return id;
    }

    public String getProviderEventId() {
        return providerEventId;
    }

    public String getEventType() {
        return eventType;
    }

    public String getProviderReference() {
        return providerReference;
    }

    public Instant getProcessedAt() {
        return processedAt;
    }
}
