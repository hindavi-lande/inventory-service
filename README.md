# inventory-service

Spring Boot 3 / Java 17 skeleton for a warehouse inventory management service.
Scope: product catalog CRUD with stock levels, reorder thresholds, product search/pagination,
and a low-stock report.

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

A product is **low stock** when `quantityInStock <= reorderLevel`.
Its **shortfall** is `max(0, reorderLevel - quantityInStock)`.

## Endpoints

### Product CRUD

- `POST /api/products` — create a product (`201`; `409` on duplicate SKU; `400` with `fieldErrors` on validation failure)
- `GET /api/products/{id}` — get one product (`404` if unknown)
- `PUT /api/products/{id}` — full replacement of mutable fields
- `DELETE /api/products/{id}` — hard delete (`204`)

### `GET /api/products` (paginated search)

Returns a page envelope. All query parameters are optional.

| Parameter  | Default        | Description                                                                 |
|------------|----------------|-----------------------------------------------------------------------------|
| `q`        | *(absent)*     | Case-insensitive substring match on `name` or `sku`. Blank/whitespace is ignored. |
| `category` | *(absent)*     | Exact, case-insensitive match on `category`. Blank/whitespace is ignored.   |
| `lowStock` | *(absent)*     | `true` keeps products with `quantityInStock <= reorderLevel`; `false` keeps the rest. |
| `page`     | `0`            | Zero-based page index. Must be `>= 0`.                                      |
| `size`     | `20`           | Page size. Must be between `1` and `100` inclusive.                         |
| `sort`     | `createdAt,desc` | `field,direction`; direction is `asc` or `desc` (case-insensitive).       |

Allowed sort fields: `id`, `sku`, `name`, `category`, `quantityInStock`, `unitPrice`,
`reorderLevel`, `createdAt`, `updatedAt`. Results are ordered by the requested field and
then by `id` ascending as a stable tie-breaker.

Example: `GET /api/products?q=drill&category=Hardware&lowStock=true&page=0&size=10&sort=unitPrice,asc`

```json
{
  "content": [
    {
      "id": "0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0",
      "sku": "SKU-1004",
      "name": "Drill Bit Set",
      "category": "Hardware",
      "quantityInStock": 0,
      "unitPrice": 24.00,
      "reorderLevel": 8,
      "createdAt": "2026-01-01T00:00:00Z",
      "updatedAt": "2026-01-01T00:00:00Z"
    }
  ],
  "page": 0,
  "size": 10,
  "totalElements": 1,
  "totalPages": 1
}
```

Filters are applied before pagination, so `totalElements` and `totalPages` always describe
the filtered set. Requesting a page beyond the last page returns `200` with an empty
`content` array and the same accurate totals.

### `GET /api/inventory/low-stock` (low-stock report)

Returns the same page envelope, restricted to products with
`quantityInStock <= reorderLevel`. Each item carries the product fields plus a computed
`shortfall` (`max(0, reorderLevel - quantityInStock)`).

| Parameter  | Default          | Description                                                                 |
|------------|------------------|-----------------------------------------------------------------------------|
| `q`        | *(absent)*       | Case-insensitive substring match on `name` or `sku`. Blank/whitespace is ignored. |
| `category` | *(absent)*       | Exact, case-insensitive match on `category`. Blank/whitespace is ignored.   |
| `page`     | `0`              | Zero-based page index. Must be `>= 0`.                                      |
| `size`     | `20`             | Page size. Must be between `1` and `100` inclusive.                         |
| `sort`     | `shortfall,desc` | `field,direction`; direction is `asc` or `desc` (case-insensitive).         |

Allowed sort fields: `id`, `sku`, `name`, `category`, `quantityInStock`, `unitPrice`,
`reorderLevel`, `shortfall`, `createdAt`, `updatedAt`. `shortfall` sorts on the computed
`reorderLevel - quantityInStock` difference, with `id` ascending as a stable tie-breaker.

Example: `GET /api/inventory/low-stock?category=Hardware&page=0&size=20`

```json
{
  "content": [
    {
      "id": "0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0",
      "sku": "SKU-1004",
      "name": "Drill Bit Set",
      "category": "Hardware",
      "quantityInStock": 0,
      "unitPrice": 24.00,
      "reorderLevel": 8,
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

### Errors

Invalid query parameters return `400` with a message naming the offending parameter:

- `page` negative or not a number, `size` outside `1..100` or not a number
- unknown sort field or invalid sort direction
- invalid `lowStock` value (anything other than `true`/`false`)

```json
{
  "status": 400,
  "error": "Bad Request",
  "message": "Query parameter 'size' must not exceed 100 but was 101",
  "fieldErrors": {},
  "timestamp": "2026-01-01T00:00:00Z"
}
```

Validation failures on request bodies (`POST`/`PUT`) keep returning `400` with a `fieldErrors`
map:

```json
{
  "status": 400,
  "error": "Bad Request",
  "message": "Validation failed",
  "fieldErrors": { "sku": "must contain only uppercase letters, digits and hyphens" },
  "timestamp": "2026-01-01T00:00:00Z"
}
```
