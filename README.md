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
- `GET /api/products` — search and page products (see query parameters below). Previously returned the full list;
  the full catalog remains reachable via `GET /api/products?page=0&size=100`.
- `GET /api/products/{id}` — get one product (`404` if unknown)
- `PUT /api/products/{id}` — full replacement of mutable fields
- `DELETE /api/products/{id}` — hard delete (`204`)
- `GET /api/inventory/low-stock` — low-stock report (see below)

### GET /api/products query parameters

All query parameters are optional:

| Parameter | Default | Description |
|-----------|---------|-------------|
| `q` | none | Case-insensitive substring match against `name` or `sku`. Blank/whitespace values are ignored. |
| `category` | none | Case-insensitive exact match against `category`. |
| `lowStock` | none | `true` returns only products where `quantityInStock <= reorderLevel`. `false` (or omitted) applies no low-stock filter. |
| `page` | `0` | Zero-based page index. Must be `>= 0`. |
| `size` | `20` | Page size. Must be between `1` and `100` inclusive. |
| `sort` | `createdAt,desc` | `field,direction` where direction is `asc` or `desc`. Allowed fields: `id`, `sku`, `name`, `category`, `quantityInStock`, `unitPrice`, `reorderLevel`, `createdAt`, `updatedAt`. |

Filters are applied before pagination and sorting. Invalid `page` (negative), invalid `size` (`<= 0` or `> 100`),
unknown sort fields, or invalid sort directions return `400 Bad Request` with a clear `message`. Requesting a page
past the end returns an empty `content` array with accurate `totalElements`/`totalPages`.

Response shape (page envelope):

```json
{
  "content": [
    {
      "id": "...",
      "sku": "SKU-1001",
      "name": "Cordless Drill",
      "category": "Hardware",
      "quantityInStock": 25,
      "unitPrice": 19.99,
      "reorderLevel": 5,
      "createdAt": "2026-01-01T00:00:00Z",
      "updatedAt": "2026-01-01T00:00:00Z"
    }
  ],
  "page": 0,
  "size": 20,
  "totalElements": 1,
  "totalPages": 1
}
```

### GET /api/inventory/low-stock

Returns the same page envelope filtered to products where `quantityInStock <= reorderLevel`. Each item includes
the product fields plus a computed `shortfall` equal to `max(reorderLevel - quantityInStock, 0)`.

Query parameters:

- `q`, `category` — optional filters with the same semantics as `GET /api/products`.
- `page` (default `0`), `size` (default `20`, max `100`) — same validation as above.
- `sort` — optional `field,direction`. Allowed fields include the product sort fields above plus `shortfall`.
  Defaults to `shortfall,desc` (largest shortfall first).

Filters are applied before pagination, and results are paginated with accurate totals:

```json
{
  "content": [
    {
      "id": "...",
      "sku": "SKU-4002",
      "name": "Low Large",
      "category": "Hardware",
      "quantityInStock": 1,
      "unitPrice": 20.00,
      "reorderLevel": 9,
      "shortfall": 8,
      "createdAt": "2026-01-01T00:00:00Z",
      "updatedAt": "2026-01-01T00:00:00Z"
    }
  ],
  "page": 0,
  "size": 20,
  "totalElements": 1,
  "totalPages": 1
}
```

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
