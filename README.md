# inventory-service

Spring Boot 3 / Java 17 warehouse inventory service.
Baseline product catalog CRUD plus warehouse stock levels, an async CSV bulk
import pipeline with validation reports, and a streaming stock CSV export.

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

Tests run with `inventory.import.sync=true` (see `src/test/resources/application.properties`)
so import jobs complete inline and assertions are deterministic. Production defaults to
asynchronous execution on a bounded thread pool.

## Domain model

- **Product** — `id` (UUID), `sku` (unique, uppercase alphanumeric + hyphens), `name`,
  `category` (optional), `quantityInStock` (aggregate total across warehouses, >= 0),
  `unitPrice` (>= 0), `reorderLevel` (>= 0), `createdAt`, `updatedAt`.
- **Warehouse** — `id` (UUID), `code` (unique, uppercase), `name`, `createdAt`.
  A `DEFAULT` warehouse is seeded at startup if missing.
- **StockLevel** — per `(warehouse, product)` stock with `quantityOnHand` (>= 0),
  `quantityReserved` (>= 0), `updatedAt`. Product CRUD keeps the `DEFAULT` warehouse
  stock level in sync so exported data reflects the product API.
- **StockLedgerEntry** — append-only stock history with type
  `OPENING | ADJUSTMENT | CORRECTION | IMPORT`, `quantityDelta`, `resultingQuantity`,
  `reason`, optional `importJobId`, `createdAt`.
- **ImportJob** — async import job state and counts: `status`
  (`PENDING | PROCESSING | COMPLETED | FAILED | PARTIALLY_COMPLETED`), `mode`
  (`CREATE_ONLY | UPSERT`), `dryRun`, `allowPartial`, `originalFilename`, `totalRows`,
  `processed`, `succeeded`, `failed`, `totalErrors`, `errorsTruncated`, timestamps,
  `failureMessage`.
- **ImportJobError** — per-row validation failure with `rowNumber` (1-based file line,
  header is row 1), `sku`, and `reasons`.

## Import CSV format

Header row is required and must be exactly, in this order:

```
sku,name,category,quantity,unitPrice,reorderLevel,warehouseCode
```

- `sku` — required, max 64 chars, pattern `^[A-Z0-9-]+$`; must be unique within the file.
- `name` — required, max 200 chars.
- `category` — optional, max 100 chars.
- `quantity` — required integer, `>= 0`.
- `unitPrice` — required decimal, `>= 0`, at most 2 decimal places.
- `reorderLevel` — required integer, `>= 0`.
- `warehouseCode` — optional; blank defaults to `DEFAULT`; otherwise must be a known
  warehouse code (matched case-insensitively, stored uppercase).

Parsing is streaming and RFC 4180 style: UTF-8 BOM is stripped, CRLF/LF/CR line endings
are accepted, quoted fields may contain commas, and quotes are escaped by doubling.
Malformed quoting, an empty file, a missing/invalid header, files over 10 MB, or more
than 50,000 data rows fail the whole job (`FAILED`) with no writes. A header-only file
is a valid zero-row `COMPLETED` job.

### Modes and transaction semantics

- `mode=CREATE_ONLY` (default) — every SKU must be new. All-or-nothing: any row error
  marks the job `FAILED` and nothing is persisted.
- `mode=UPSERT` — existing products are updated; stock level changes go through the
  ledger. A `CORRECTION` ledger entry is written only when the target warehouse's
  `quantityOnHand` actually changes.
- `allowPartial=true` — valid rows are committed in transactional batches of 500 and
  invalid rows are reported. Result is `PARTIALLY_COMPLETED` when some rows succeeded
  and some failed, `FAILED` when no row was valid.
- `dryRun=true` — performs full validation and returns the same report shape and counts
  (`succeeded` = rows that would be imported, `failed` = invalid rows) with status
  `COMPLETED` and no product/stock/ledger writes.

## Endpoints

### Products

- `POST /api/products` — create a product (`201`; `409` on duplicate SKU; `400` with `fieldErrors` on validation failure)
- `GET /api/products` — list all products
- `GET /api/products/{id}` — get one product (`404` if unknown)
- `PUT /api/products/{id}` — full replacement of mutable fields
- `DELETE /api/products/{id}` — hard delete (`204`)

### Imports

- `POST /api/imports` — `multipart/form-data` with part `file` (CSV); optional query
  params `dryRun=true|false` (default `false`), `mode=CREATE_ONLY|UPSERT` (default
  `CREATE_ONLY`), `allowPartial=true|false` (default `false`). Returns `202 Accepted`
  with `Location: /api/imports/{id}` and the job body. Processing happens on an async
  executor and never blocks the HTTP request.
- `GET /api/imports?page=0&size=20` — paginated jobs, newest first. Response shape:
  `{ content, page, size, totalElements, totalPages, numberOfElements, first, last }`.
- `GET /api/imports/{id}` — job status, counts, timestamps, `failureMessage`, and the
  first page of errors. Optional `errorPage` and `errorSize` (default 100, max 500).
- `GET /api/imports/{id}/errors?page=0&size=100` — paginated row errors with
  `rowNumber`, `sku`, `reasons`.

Job statuses: `PENDING` (created, waiting) -> `PROCESSING` (running) ->
`COMPLETED` (no failures), `FAILED` (file-level failure or no rows imported), or
`PARTIALLY_COMPLETED` (some rows committed, some invalid).

Example:

```bash
# Validate without writing
curl -i -X POST http://localhost:4007/api/imports \
  -F "file=@products.csv" -F "dryRun=true"

# Async create-only import
curl -i -X POST "http://localhost:4007/api/imports?mode=CREATE_ONLY" \
  -F "file=@products.csv"

# Poll job + errors
curl http://localhost:4007/api/imports/<job-id>
curl "http://localhost:4007/api/imports/<job-id>/errors?page=0&size=50"

# Upsert with partial commits
curl -X POST "http://localhost:4007/api/imports?mode=UPSERT&allowPartial=true" \
  -F "file=@products.csv"
```

### Stock export

- `GET /api/exports/stock?format=csv&warehouseCode=DEFAULT` — streams CSV as an
  attachment (`Content-Disposition: attachment; filename="stock-export.csv"`).
  Columns: `sku,name,category,warehouseCode,quantityOnHand,quantityReserved,available,unitPrice,reorderLevel`.
  `warehouseCode` is optional. Rows are fetched in keyset-paginated batches so the
  full dataset is never loaded into memory. Only `format=csv` is supported; any other
  format returns `400`.

```bash
curl -O -J "http://localhost:4007/api/exports/stock?format=csv"
curl -O -J "http://localhost:4007/api/exports/stock?format=csv&warehouseCode=DEFAULT"
```

## Configuration

| Property | Default | Purpose |
| --- | --- | --- |
| `inventory.import.sync` | `false` | Run jobs inline (test profile sets `true`) |
| `inventory.import.max-file-size-bytes` | `10485760` | Max upload size (10 MB) |
| `inventory.import.max-rows` | `50000` | Max data rows per file |
| `inventory.import.batch-size` | `500` | Rows per transactional batch when `allowPartial=true` |
| `inventory.import.max-stored-errors` | `10000` | Cap on persisted error rows; `errorsTruncated` signals overflow |
| `inventory.import.export-batch-size` | `500` | Export keyset page size |
| `inventory.import.temp-dir` | `java.io.tmpdir` | Upload temp directory (files deleted after processing) |

`spring.servlet.multipart.max-file-size` is set slightly above 10 MB (12 MB) so uploads
between 10 and 12 MB are accepted by the servlet container and then fail as `FAILED`
jobs in the processor; larger uploads return `413`.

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
