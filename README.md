# inventory-service

Spring Boot 3 / Java 17 skeleton for a warehouse inventory management service.
Baseline scope: product catalog CRUD with stock levels and reorder thresholds.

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
  `category` (optional), `quantityInStock` (>= 0), `unitPrice` (>= 0), `reorderLevel` (>= 0),
  `createdAt`, `updatedAt`, `version` (optimistic locking).
- **StockAdjustment** — append-only ledger row: `id` (UUID), `productId`, `type`
  (`RECEIPT`, `SALE`, `DAMAGE`, `RETURN`, `CORRECTION`), `quantityDelta` (signed, non-zero),
  `resultingQuantity`, `reason` (optional), `performedBy`, `timestamp`.

## Endpoints

- `POST /api/products` — create a product (`201`; `409` on duplicate SKU; `400` with `fieldErrors` on validation failure)
- `GET /api/products` — list all products
- `GET /api/products/{id}` — get one product (`404` if unknown)
- `PUT /api/products/{id}` — full replacement of mutable fields
- `DELETE /api/products/{id}` — hard delete (`204`)

### Stock adjustments

- `POST /api/products/{id}/adjustments` — record a stock movement (`201`). Atomically updates
  `Product.quantityInStock` and persists the ledger row in one transaction.
- `GET /api/products/{id}/adjustments` — list adjustments newest-first; optional `?type=DAMAGE`
  filter (`DAMAGE` is one of the adjustment types).

Request body:

```json
{
  "type": "RECEIPT",
  "quantityDelta": 25,
  "reason": "Supplier delivery",
  "performedBy": "warehouse-worker-1"
}
```

`type` must be one of `RECEIPT`, `SALE`, `DAMAGE`, `RETURN`, `CORRECTION`; `quantityDelta` is a
non-zero integer (positive increases stock, negative decreases it); `reason` is optional;
`performedBy` is required.

`201 Created` response:

```json
{
  "id": "3f2c1b0a-9e8d-4c7b-8a6f-5e4d3c2b1a09",
  "type": "RECEIPT",
  "delta": 25,
  "resultingQuantity": 125,
  "reason": "Supplier delivery",
  "performedBy": "warehouse-worker-1",
  "timestamp": "2026-01-01T00:00:00Z"
}
```

Error cases:

- `400 Bad Request` — missing/invalid `type`, missing/zero `quantityDelta`, missing `performedBy`
  (`fieldErrors` identifies the offending fields).
- `404 Not Found` — unknown product id on POST or GET.
- `409 Conflict` — adjustment would make `quantityInStock` negative (`Insufficient stock`); neither
  the product nor the ledger is changed.

`PUT /api/products/{id}` writes a `CORRECTION` adjustment (performed by `system`, with an
explanatory reason) whenever `quantityInStock` changes. If the quantity is unchanged, no
adjustment is written. Clients may send the current `version` from `ProductResponse` in the PUT
body; a stale version is rejected with `409 Conflict` and the message
`Product was modified concurrently; please retry`. Product updates also use JPA `@Version`
optimistic locking, so genuinely concurrent writes return the same `409` response and must be
retried.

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
