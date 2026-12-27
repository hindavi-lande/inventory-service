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
  `createdAt`, `updatedAt`, `version` (optimistic locking version, not exposed in the API).
- **StockAdjustment** — immutable ledger entry recorded in `stock_adjustments`:
  `id` (UUID), `product` (`product_id`, not null), `type` (`RECEIPT`, `SALE`, `DAMAGE`,
  `RETURN`, `CORRECTION`), `quantityDelta` (non-zero signed change), `resultingQuantity`,
  `reason` (optional, max 255), `performedBy` (max 120), `createdAt`.

## Endpoints

- `POST /api/products` — create a product (`201`; `409` on duplicate SKU; `400` with `fieldErrors` on validation failure)
- `GET /api/products` — list all products
- `GET /api/products/{id}` — get one product (`404` if unknown)
- `PUT /api/products/{id}` — full replacement of mutable fields
- `DELETE /api/products/{id}` — hard delete (`204`)

### Adjustments

- `POST /api/products/{id}/adjustments` — record a stock movement. Updates the product's
  `quantityInStock` in the same transaction and returns `201 Created`.
- `GET /api/products/{id}/adjustments` — list adjustments newest-first. Optional `?type=DAMAGE`
  filters by adjustment type. Unknown product returns `404`.

Request payload (`type` must be one of `RECEIPT`, `SALE`, `DAMAGE`, `RETURN`, `CORRECTION`;
`quantityDelta` is non-zero, positive increases stock, negative decreases it):

```json
{
  "type": "DAMAGE",
  "quantityDelta": -3,
  "reason": "Dropped in aisle 4",
  "performedBy": "jdoe"
}
```

Response (`201 Created`):

```json
{
  "id": "7e4f0c2a-1b2c-3d4e-5f60-718293a4b5c6",
  "productId": "0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0",
  "type": "DAMAGE",
  "delta": -3,
  "resultingQuantity": 12,
  "reason": "Dropped in aisle 4",
  "performedBy": "jdoe",
  "timestamp": "2026-01-01T00:00:00Z"
}
```

Error responses:

- `400 Bad Request` with `fieldErrors.quantityDelta` when `quantityDelta` is zero, or
  `fieldErrors.type` when `type` is unknown.
- `404 Not Found` when the product does not exist.
- `409 Conflict` when `quantityInStock + quantityDelta < 0`; the response message reports
  available stock and the requested delta and no changes are persisted.
- `409 Conflict` on a stale concurrent write: `Product was modified concurrently; retry the operation`.

`PUT /api/products/{id}` that changes `quantityInStock` also records a `CORRECTION`
adjustment with `performedBy: "system"` and reason
`System: quantity updated via PUT /api/products/{id}`. A PUT with unchanged quantity
records no adjustment.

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
