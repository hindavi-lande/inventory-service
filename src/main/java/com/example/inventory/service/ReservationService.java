package com.example.inventory.service;

import com.example.inventory.dto.PageResponse;
import com.example.inventory.dto.ReservationRequest;
import com.example.inventory.dto.ReservationResponse;
import com.example.inventory.entity.IdempotencyRecord;
import com.example.inventory.entity.LedgerEntry;
import com.example.inventory.entity.Product;
import com.example.inventory.entity.Reservation;
import com.example.inventory.entity.ReservationStatus;
import com.example.inventory.entity.StockLevel;
import com.example.inventory.exception.IdempotencyConflictException;
import com.example.inventory.exception.InsufficientStockException;
import com.example.inventory.exception.InvalidReservationStateException;
import com.example.inventory.exception.MissingIdempotencyKeyException;
import com.example.inventory.exception.ResourceNotFoundException;
import com.example.inventory.repository.LedgerEntryRepository;
import com.example.inventory.repository.ProductRepository;
import com.example.inventory.repository.ReservationRepository;
import com.example.inventory.repository.StockLevelRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Service
public class ReservationService {

    private static final int MAX_IDEMPOTENCY_RETRIES = 5;

    private final ReservationRepository reservationRepository;
    private final StockLevelRepository stockLevelRepository;
    private final ProductRepository productRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final IdempotencyService idempotencyService;
    private final ReservationExpiryService reservationExpiryService;
    private final Clock clock;
    private final TransactionTemplate transactionTemplate;

    public ReservationService(ReservationRepository reservationRepository,
                              StockLevelRepository stockLevelRepository,
                              ProductRepository productRepository,
                              LedgerEntryRepository ledgerEntryRepository,
                              IdempotencyService idempotencyService,
                              ReservationExpiryService reservationExpiryService,
                              Clock clock,
                              PlatformTransactionManager transactionManager) {
        this.reservationRepository = reservationRepository;
        this.stockLevelRepository = stockLevelRepository;
        this.productRepository = productRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.idempotencyService = idempotencyService;
        this.reservationExpiryService = reservationExpiryService;
        this.clock = clock;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public ReservationResponse create(String idempotencyKey, ReservationRequest request) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new MissingIdempotencyKeyException();
        }
        String requestHash = idempotencyService.hashPayload(request);

        Optional<IdempotencyRecord> existing = idempotencyService.find(idempotencyKey);
        if (existing.isPresent()) {
            return idempotencyService.resolveReplay(existing.get(), requestHash);
        }

        for (int attempt = 0; attempt < MAX_IDEMPOTENCY_RETRIES; attempt++) {
            try {
                return transactionTemplate.execute(status ->
                        createInTransaction(idempotencyKey, requestHash, request));
            } catch (DataIntegrityViolationException ex) {
                Optional<IdempotencyRecord> replayed = idempotencyService.find(idempotencyKey);
                if (replayed.isPresent()) {
                    return idempotencyService.resolveReplay(replayed.get(), requestHash);
                }
                if (attempt == MAX_IDEMPOTENCY_RETRIES - 1) {
                    throw ex;
                }
                try {
                    Thread.sleep(50L);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Interrupted while retrying reservation creation", interrupted);
                }
            }
        }
        throw new IdempotencyConflictException(idempotencyKey);
    }

    private ReservationResponse createInTransaction(String idempotencyKey, String requestHash,
                                                    ReservationRequest request) {
        Optional<IdempotencyRecord> existing = idempotencyService.find(idempotencyKey);
        if (existing.isPresent()) {
            return idempotencyService.resolveReplay(existing.get(), requestHash);
        }
        // Insert the idempotency key first so concurrent duplicates serialize on the
        // unique key before touching stock, and roll back cleanly if stock is insufficient.
        IdempotencyRecord record = idempotencyService.claimKey(idempotencyKey, requestHash);

        ensureStockLevel(request.productId(), request.warehouseId());

        int reserved = stockLevelRepository.reserveStock(
                request.productId(), request.warehouseId(), request.quantity());
        if (reserved == 0) {
            int available = stockLevelRepository.findByProductIdAndWarehouseId(
                            request.productId(), request.warehouseId())
                    .map(StockLevel::getAvailable)
                    .orElse(0);
            throw new InsufficientStockException(
                    request.productId(), request.warehouseId(), request.quantity(), available);
        }

        Instant now = clock.instant();
        Instant expiresAt = now.plusSeconds(request.ttlSeconds());
        Reservation reservation = new Reservation(
                request.productId(),
                request.warehouseId(),
                request.quantity(),
                request.reference(),
                request.ttlSeconds(),
                expiresAt);
        Reservation saved = reservationRepository.saveAndFlush(reservation);
        ReservationResponse response = ReservationResponse.from(saved);
        idempotencyService.completeRecord(record, response);
        return response;
    }

    private void ensureStockLevel(UUID productId, String warehouseId) {
        if (stockLevelRepository.findByProductIdAndWarehouseId(productId, warehouseId).isPresent()) {
            return;
        }
        Product product = productRepository.findById(productId).orElse(null);
        if (product == null) {
            return;
        }
        stockLevelRepository.saveAndFlush(
                new StockLevel(productId, warehouseId, product.getQuantityInStock(), 0));
    }

    public ReservationResponse confirm(UUID id) {
        Reservation reservation = loadReservation(id);
        if (reservation.getStatus() == ReservationStatus.ACTIVE && isExpired(reservation)) {
            reservationExpiryService.expireReservation(id);
            reservation = loadReservation(id);
        }
        if (reservation.getStatus() == ReservationStatus.CONFIRMED) {
            return ReservationResponse.from(reservation);
        }
        if (reservation.getStatus() != ReservationStatus.ACTIVE) {
            throw new InvalidReservationStateException(id, reservation.getStatus(), "confirmed");
        }
        return transactionTemplate.execute(status -> confirmInTransaction(id));
    }

    private ReservationResponse confirmInTransaction(UUID id) {
        Reservation reservation = reservationRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Reservation", id));
        int updated = reservationRepository.transitionStatus(
                id, ReservationStatus.ACTIVE, ReservationStatus.CONFIRMED, clock.instant());
        if (updated == 1) {
            int stockUpdated = stockLevelRepository.confirmSale(
                    reservation.getProductId(), reservation.getWarehouseId(), reservation.getQuantity());
            if (stockUpdated != 1) {
                throw new IllegalStateException(
                        "Reserved stock missing while confirming reservation " + id);
            }
            if (!ledgerEntryRepository.existsByReservationIdAndType(id, LedgerEntry.TYPE_SALE)) {
                ledgerEntryRepository.saveAndFlush(new LedgerEntry(
                        id,
                        reservation.getProductId(),
                        reservation.getWarehouseId(),
                        reservation.getQuantity(),
                        LedgerEntry.TYPE_SALE));
            }
            return ReservationResponse.from(loadReservation(id));
        }
        Reservation current = loadReservation(id);
        if (current.getStatus() == ReservationStatus.CONFIRMED) {
            return ReservationResponse.from(current);
        }
        throw new InvalidReservationStateException(id, current.getStatus(), "confirmed");
    }

    public ReservationResponse release(UUID id) {
        Reservation reservation = loadReservation(id);
        if (reservation.getStatus() == ReservationStatus.ACTIVE && isExpired(reservation)) {
            reservationExpiryService.expireReservation(id);
            reservation = loadReservation(id);
        }
        if (reservation.getStatus() == ReservationStatus.RELEASED
                || reservation.getStatus() == ReservationStatus.EXPIRED) {
            return ReservationResponse.from(reservation);
        }
        if (reservation.getStatus() != ReservationStatus.ACTIVE) {
            throw new InvalidReservationStateException(id, reservation.getStatus(), "released");
        }
        return transactionTemplate.execute(status -> releaseInTransaction(id));
    }

    private ReservationResponse releaseInTransaction(UUID id) {
        Reservation reservation = reservationRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Reservation", id));
        int updated = reservationRepository.transitionStatus(
                id, ReservationStatus.ACTIVE, ReservationStatus.RELEASED, clock.instant());
        if (updated == 1) {
            int stockUpdated = stockLevelRepository.releaseStock(
                    reservation.getProductId(), reservation.getWarehouseId(), reservation.getQuantity());
            if (stockUpdated != 1) {
                throw new IllegalStateException(
                        "Reserved stock missing while releasing reservation " + id);
            }
            return ReservationResponse.from(loadReservation(id));
        }
        Reservation current = loadReservation(id);
        if (current.getStatus() == ReservationStatus.RELEASED
                || current.getStatus() == ReservationStatus.EXPIRED) {
            return ReservationResponse.from(current);
        }
        throw new InvalidReservationStateException(id, current.getStatus(), "released");
    }

    public ReservationResponse findById(UUID id) {
        return ReservationResponse.from(loadReservation(id));
    }

    public PageResponse<ReservationResponse> findAll(ReservationStatus status, UUID productId,
                                                     int page, int size) {
        if (page < 0 || size < 1 || size > 200) {
            throw new IllegalArgumentException("Invalid pagination parameters");
        }
        Pageable pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.ASC, "createdAt"));
        Page<Reservation> result;
        if (status != null && productId != null) {
            result = reservationRepository.findByStatusAndProductId(status, productId, pageable);
        } else if (status != null) {
            result = reservationRepository.findByStatus(status, pageable);
        } else if (productId != null) {
            result = reservationRepository.findByProductId(productId, pageable);
        } else {
            result = reservationRepository.findAll(pageable);
        }
        return PageResponse.from(result.map(ReservationResponse::from));
    }

    public int expireDueReservations() {
        return reservationExpiryService.expireDueReservations();
    }

    private Reservation loadReservation(UUID id) {
        return reservationRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Reservation", id));
    }

    private boolean isExpired(Reservation reservation) {
        return !reservation.getExpiresAt().isAfter(clock.instant());
    }
}
