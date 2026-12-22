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
  `createdAt`, `updatedAt`.

## Endpoints

- `POST /api/products` — create a product (`201`; `409` on duplicate SKU; `400` with `fieldErrors` on validation failure)
- `GET /api/products` — list all products
- `GET /api/products/{id}` — get one product (`404` if unknown)
- `PUT /api/products/{id}` — full replacement of mutable fields
- `DELETE /api/products/{id}` — hard delete (`204`)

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
