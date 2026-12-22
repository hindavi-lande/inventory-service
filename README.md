# inventory-service

Spring Boot 3 / Java 17 skeleton for a warehouse inventory management service.
Scope: product catalog CRUD plus the reservation engine with TTL expiry and atomic allocation.

## Run

```bash
mvn spring-boot:run
```

Listens on `http://localhost:4007`. Uses an in-memory H2 database; data resets on restart.
H2 console is not enabled.

## Tests

```bash
mvn test
```

Integration tests disable the scheduled expiry job by default so tests can trigger expiry
deterministically.

## Domain model

- **Product** — `id` (UUID), `sku` (unique, uppercase alphanumeric + hyphens), `name`,
  `category` (optional), `quantityInStock` (>= 0), `unitPrice` (>= 0), `reorderLevel` (>= 0),
  `createdAt`, `updatedAt`.
- **StockLevel** — per product/warehouse stock position: `productId`, `warehouseId`,
  `quantityOnHand`, `quantityReserved`, optimistic `version`. Unique per product + warehouse.
  Reservations allocate against this table. When no row exists yet, a row is provisioned from
  `Product.quantityInStock` if the product exists.
- **Reservation** — `id`, `productId`, `warehouseId`, `quantity`, `status`, `reference`,
  `ttlSeconds`, `expiresAt`, `createdAt`, `updatedAt`, optimistic `version`.
- **LedgerEntry** — `reservationId`, `productId`, `warehouseId`, `quantity`, `type` (`SALE`),
  `createdAt`. Unique per reservation + type so a reservation can produce at most one SALE entry.
- **IdempotencyRecord** — `key`, `payloadHash`, `responseStatus`, `responseBody`, `createdAt`.

## Reservation state machine

```
ACTIVE ──confirm──▶ CONFIRMED   (terminal; duplicate confirm returns 200)
ACTIVE ──release──▶ RELEASED    (terminal; duplicate release returns 200)
ACTIVE ──TTL─────▶ EXPIRED      (terminal; release returns 200, confirm returns 409)
```

- Confirm (`ACTIVE -> CONFIRMED`): atomically decrements `quantityOnHand` and
  `quantityReserved` and writes exactly one `SALE` ledger entry.
- Release (`ACTIVE -> RELEASED`): atomically decrements `quantityReserved` only.
- Expiry (`ACTIVE -> EXPIRED`): atomically decrements `quantityReserved` only, same as release.
- Invalid transitions return `409` with the current state in the error message.
- Expired reservations are also detected lazily on confirm/release access: the expiry
  transition and stock release are committed in a `REQUIRES_NEW` transaction first, then the
  confirm/release semantics are applied (confirm -> `409`, release -> `200` idempotent).
- All stock movements use conditional SQL updates and optimistic/version guards so concurrent
  confirms or releases cannot double-apply stock changes or produce duplicate ledger entries.

## Endpoints

### Products

- `POST /api/products` — create a product (`201`; `409` on duplicate SKU; `400` with `fieldErrors` on validation failure)
- `GET /api/products` — list all products
- `GET /api/products/{id}` — get one product (`404` if unknown)
- `PUT /api/products/{id}` — full replacement of mutable fields
- `DELETE /api/products/{id}` — hard delete (`204`)

### Reservations

- `POST /api/reservations` — create a reservation (`201`; `400` if `Idempotency-Key` missing or body invalid; `409` on insufficient available stock or idempotency conflict)

  Header: `Idempotency-Key` (required).

  Request body:

  ```json
  {
    "productId": "8f14e45f-ceea-467a-9e8d-8b3f1c2d4e5f",
    "warehouseId": "WH-1",
    "quantity": 3,
    "ttlSeconds": 300,
    "reference": "order-123"
  }
  ```

  Validation: `productId` and `warehouseId` required, `quantity >= 1`,
  `ttlSeconds` in `60..86400` inclusive, `reference` max 255 characters.

  Behavior: `available = quantityOnHand - quantityReserved`; if `available < quantity`
  returns `409` and changes nothing. `expiresAt = now + ttlSeconds`. The reservation is
  created `ACTIVE` and `StockLevel.quantityReserved` is incremented atomically. The same
  key with the same payload replays the stored `201` response without additional side
  effects; the same key with a different payload returns `409`.

  Response (`201`):

  ```json
  {
    "id": "0b1c2d3e-4f50-6172-8394-a5b6c7d8e9f0",
    "productId": "8f14e45f-ceea-467a-9e8d-8b3f1c2d4e5f",
    "warehouseId": "WH-1",
    "quantity": 3,
    "status": "ACTIVE",
    "reference": "order-123",
    "ttlSeconds": 300,
    "expiresAt": "2026-01-01T00:05:00Z",
    "createdAt": "2026-01-01T00:00:00Z",
    "updatedAt": "2026-01-01T00:00:00Z"
  }
  ```

- `POST /api/reservations/{id}/confirm` — confirm an ACTIVE reservation (`200`; `409` for
  invalid state such as `RELEASED`/`EXPIRED`; `404` if unknown). Repeated confirms on a
  `CONFIRMED` reservation return `200` unchanged with no new ledger entry.
- `POST /api/reservations/{id}/release` — release an ACTIVE reservation (`200`; `409` for
  `CONFIRMED`; `404` if unknown). Repeated releases on `RELEASED` or `EXPIRED` return `200`
  unchanged.
- `GET /api/reservations/{id}` — get one reservation (`404` if unknown).
- `GET /api/reservations?status=ACTIVE&productId={uuid}&page=0&size=20` — paginated list
  with optional `status` and `productId` filters. Page envelope:

  ```json
  {
    "content": [ /* ReservationResponse items */ ],
    "page": 0,
    "size": 20,
    "totalElements": 3,
    "totalPages": 1
  }
  ```

- `POST /api/reservations/expire` — manually trigger the expiry scan; returns
  `{"expired": <count>}`. Intended for operators and tests.

### Expiry configuration

The scheduled expiry job scans `ACTIVE` reservations where `expiresAt <= now` and expires
each one atomically (conditional `ACTIVE -> EXPIRED` transition plus reserved-stock release).

```properties
inventory.reservations.expiry.enabled=true          # set false to disable the scheduler
inventory.reservations.expiry.interval-ms=30000     # fixed delay between runs
inventory.reservations.expiry.initial-delay-ms=30000
```

Tests set `inventory.reservations.expiry.enabled=false` by default
(`src/test/resources/config/application.properties`) and trigger expiry through
`ReservationExpiryService.expireDueReservations()`,
`ReservationService.expireDueReservations()`, or `POST /api/reservations/expire`.

## Errors

Errors are returned as JSON:

```json
{
  "status": 400,
  "error": "Bad Request",
  "message": "Validation failed",
  "fieldErrors": { "sku": "must contain only uppercase letters, digits and hyphens" },
  "timestamp": "2026-01-01T00:00:00Z"
}
```

`409` responses for reservation conflicts include the current state in `message`.
