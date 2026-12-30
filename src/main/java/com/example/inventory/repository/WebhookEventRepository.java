package com.example.inventory.repository;

import com.example.inventory.entity.WebhookEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface WebhookEventRepository extends JpaRepository<WebhookEvent, UUID> {

    Optional<WebhookEvent> findByProviderEventId(String providerEventId);

    boolean existsByProviderEventId(String providerEventId);
}
