# inventory-service

Spring Boot 3 / Java 17 warehouse inventory management service: product catalog, multi-warehouse
stock levels, and atomic, idempotent stock transfers.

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

## Domain model

- **Product** — `id` (UUID), `sku` (unique, uppercase alphanumeric + hyphens), `name`,
  `category` (optional), `unitPrice` (>= 0), `reorderLevel` (>= 0), `createdAt`, `updatedAt`.
  `quantityInStock` is **derived**: it is the sum of `StockLevel.quantityOnHand` across all
  warehouses and is never persisted on the product row.
- **Warehouse** — `id` (UUID), `code` (unique, uppercase alphanumeric + hyphens), `name`,
  `address`, `active`, `createdAt`, `updatedAt`.
- **StockLevel** — keyed by `(productId, warehouseId)` (unique constraint), with
  `quantityOnHand`, `quantityReserved`, `quantityAvailable = quantityOnHand - quantityReserved`,
  a JPA `@Version` for optimistic locking, and timestamps.
- **Transfer** — `id`, `productId`, `fromWarehouseId`, `toWarehouseId`, `quantity`,
  `status` (`PENDING` / `COMPLETED` / `FAILED`), unique `idempotencyKey`, `requestHash`,
  failure details, and `createdAt` / `completedAt` / `failedAt` timestamps.
- **StockLedgerEntry** — minimal movement ledger: `productId`, `warehouseId`, `delta`,
  `movementType` (`RECEIVE` / `TRANSFER_OUT` / `TRANSFER_IN`), optional `transferId`, `createdAt`.

## Endpoints

### Products

- `POST /api/products` — create a product (`201`; `409` on duplicate SKU; `400` with `fieldErrors`
  on validation failure). Any `quantityInStock` in the body is ignored; new products start at zero
  stock across all warehouses.
- `GET /api/products` — list all products (with derived `quantityInStock`)
- `GET /api/products/{id}` — get one product (`404` if unknown)
- `PUT /api/products/{id}` — full replacement of mutable fields. `quantityInStock` is read-only
  here: a supplied value is ignored (the response still reflects the derived warehouse total).
- `DELETE /api/products/{id}` — hard delete (`204`); also removes that product's stock levels.
- `GET /api/products/{id}/stock` — per-warehouse stock breakdown plus `totalOnHand`,
  `totalReserved`, and `totalAvailable` (`sum(quantityOnHand - quantityReserved)`).

### Warehouses

- `POST /api/warehouses` — create a warehouse (`201`; `409` on duplicate code; `400` on validation
  failure). `active` defaults to `true` when omitted.
- `GET /api/warehouses` — list warehouses ordered by code
- `GET /api/warehouses/{id}` — get one warehouse (`404` if unknown)
- `PUT /api/warehouses/{id}` — full replacement; use `"active": false` to deactivate
- `DELETE /api/warehouses/{id}` — delete an empty warehouse (`204`); `409` if stock levels exist

### Stock

- `POST /api/warehouses/{warehouseId}/stock` — receive stock for a product (`201`):
  ```json
  { "productId": "<uuid>", "quantity": 10 }
  ```
  Creates the `StockLevel` if absent or increments `quantityOnHand`, and writes a `RECEIVE`
  ledger entry. `quantity` must be positive (`400`). Returns `404` for an unknown warehouse or
  product and `409` if the warehouse is inactive.
- `GET /api/warehouses/{warehouseId}/stock?page=0&size=20` — paginated stock levels for the
  warehouse (Spring `Page` JSON with `content`, `totalElements`, `totalPages`).

### Transfers

- `POST /api/transfers` — move stock atomically between two warehouses (`201`, status
  `COMPLETED`). Optional `Idempotency-Key` header.
  ```json
  {
    "productId": "<uuid>",
    "fromWarehouseId": "<uuid>",
    "toWarehouseId": "<uuid>",
    "quantity": 4
  }
  ```
  Validation and behavior:
  - source and target warehouses must differ (`400`), both must exist (`404`) and be active
    (`409`), the product must exist (`404`), and `quantity` must be positive (`400`);
  - source available (`quantityOnHand - quantityReserved`) must be `>= quantity`, otherwise the
    transfer is recorded as `FAILED` and `409` is returned with `available` and `requested` in the
    response body; stock and ledger are left unchanged;
  - on success, source `quantityOnHand` decreases, target `quantityOnHand` increases, two ledger
    entries (`TRANSFER_OUT` and `TRANSFER_IN`) are written, and the transfer is marked `COMPLETED`
    with a `completedAt` timestamp — all in one transaction;
  - `Idempotency-Key` replay with the same payload returns the original transfer result without
    moving stock again; reusing the key with a different payload returns `409`;
  - optimistic locking (`@Version` on `StockLevel`) prevents overselling and lost updates under
    concurrent transfers. Conflicting attempts are retried a bounded number of times (5) with
    backoff, then `409` is returned.

Errors are returned as JSON:

```json
{
  "status": 409,
  "error": "Conflict",
  "message": "Insufficient stock in warehouse WH-A: available=3, requested=5",
  "fieldErrors": {},
  "timestamp": "2026-01-01T00:00:00Z",
  "available": 3,
  "requested": 5
}
```

Validation errors include `fieldErrors`:

```json
{
  "status": 400,
  "error": "Bad Request",
  "message": "Validation failed",
  "fieldErrors": { "sku": "must contain only uppercase letters, digits and hyphens" },
  "timestamp": "2026-01-01T00:00:00Z"
}
```
