# inventory-service

Spring Boot 3 / Java 17 service for warehouse inventory management and payments.
Scope: product catalog CRUD with stock levels and reorder thresholds, plus a provider-agnostic
payment gateway with Stripe as the default provider and a deterministic mock provider for tests.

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

Tests use the `test` profile (`src/test/resources/application-test.yml`), which selects the mock
payment provider with dummy secrets. No live Stripe credentials or network calls are required.

## Domain model

- **Product** — `id` (UUID), `sku` (unique, uppercase alphanumeric + hyphens), `name`,
  `category` (optional), `quantityInStock` (>= 0), `unitPrice` (>= 0), `reorderLevel` (>= 0),
  `createdAt`, `updatedAt`.
- **Payment** — `id` (UUID), `orderId` (external order reference), `amount` (decimal 12,2),
  `currency` (supported ISO code), `status`, unique `providerReference`, unique `idempotencyKey`,
  `version` (optimistic locking), `createdAt`, `updatedAt`.
- **PaymentTransaction** — audit trail for each payment lifecycle action: `type`
  (`CHARGE`, `REFUND`, `CANCEL`, `WEBHOOK`), `amount`, resulting `status`, provider reference,
  provider event id (for webhooks), `note`, `createdAt`.
- **WebhookEvent** — deduplication record with unique `providerEventId`, `eventType`,
  `providerReference`, and `processedAt`.

### Payment status lifecycle

`PENDING -> AUTHORIZED -> CAPTURED -> REFUNDED`

- `PENDING`, `AUTHORIZED` can transition to `CAPTURED`, `FAILED`, or `CANCELED`.
- `CAPTURED` can transition to `REFUNDED`.
- `FAILED`, `CANCELED`, and `REFUNDED` are terminal.
- Webhook status updates are forward-only and idempotent. Duplicate provider event ids and stale
  transitions are acknowledged with `200` and treated as no-ops.

## Endpoints

### Products

- `POST /api/products` — create a product (`201`; `409` on duplicate SKU; `400` with `fieldErrors` on validation failure)
- `GET /api/products` — list all products
- `GET /api/products/{id}` — get one product (`404` if unknown)
- `PUT /api/products/{id}` — full replacement of mutable fields
- `DELETE /api/products/{id}` — hard delete (`204`)

### Payments

- `POST /api/payments` — create a payment. Requires an `Idempotency-Key` header.
  Returns `201` for a new payment and `200` when an identical retry matches an existing payment.
  Reusing the same key with a different payload returns `409`.
- `GET /api/payments/{id}` — retrieve payment status by UUID (`404` if unknown).
- `GET /api/payments/provider/{providerReference}` — retrieve payment by provider reference
  (`404` if unknown).
- `POST /api/payments/{id}/refund` — refund a `CAPTURED` payment to `REFUNDED`, or cancel a
  `PENDING`/`AUTHORIZED` payment to `CANCELED`. An optional JSON body may include `reason`
  and, for captured refunds, the full payment `amount`. Invalid transitions return `409`.
- `POST /api/payments/webhook` — provider webhook endpoint. Verifies the signature against the
  exact raw request body before parsing, updates status idempotently, and records the event.
  Invalid signatures return `400`; provider failures on outbound calls return `502`.

#### Create payment

Request:

```bash
curl -X POST http://localhost:4007/api/payments \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: order-1001-payment' \
  -d '{
    "orderId": "order-1001",
    "amount": 49.99,
    "currency": "USD",
    "description": "Order 1001"
  }'
```

Response (`201` new, or `200` for an identical idempotent replay):

```json
{
  "id": "0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0",
  "orderId": "order-1001",
  "amount": 49.99,
  "currency": "USD",
  "status": "CAPTURED",
  "providerReference": "mock_pi_6f1d...",
  "idempotencyKey": "order-1001-payment",
  "version": 1,
  "createdAt": "2026-01-01T00:00:00Z",
  "updatedAt": "2026-01-01T00:00:00Z"
}
```

Idempotency semantics: an identical retry (same `Idempotency-Key` plus the same `orderId`,
`amount`, and `currency`) returns the stored payment with `200` and does not call the provider
again. The same key with a different payload returns `409 Conflict`.

#### Refund or cancel

```bash
curl -X POST http://localhost:4007/api/payments/{id}/refund \
  -H 'Content-Type: application/json' \
  -d '{"reason": "customer request"}'
```

A captured payment becomes `REFUNDED`; a pending or authorized payment becomes `CANCELED`.
Other states return `409`. Provider failures return `502`.

#### Webhook

```bash
curl -X POST http://localhost:4007/api/payments/webhook \
  -H 'Content-Type: application/json' \
  -H 'Stripe-Signature: t=...,v1=...' \
  -d @event.json
```

Response:

```json
{
  "received": true,
  "processed": true,
  "providerEventId": "evt_123",
  "paymentId": "0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0",
  "status": "CAPTURED",
  "message": "Payment status updated to CAPTURED"
}
```

Duplicate or stale events return `200` with `"processed": false`.

### Mock provider webhook format

When `PAYMENT_PROVIDER=mock`, configure `PAYMENT_MOCK_WEBHOOK_SECRET` and compute the
`X-Mock-Signature` header as the lowercase hex HMAC-SHA256 of the raw request body using that
secret. Example payload:

```json
{
  "id": "evt_123",
  "type": "payment_intent.succeeded",
  "data": {
    "providerReference": "mock_pi_abc",
    "status": "CAPTURED",
    "note": "captured by mock provider"
  }
}
```

If `data.status` is omitted, the target status is derived from the event `type`
(`payment_intent.succeeded` -> `CAPTURED`, `payment_intent.amount_capturable_updated` ->
`AUTHORIZED`, `payment_intent.payment_failed` -> `FAILED`, `payment_intent.canceled` ->
`CANCELED`, `payment_intent.refunded` / `charge.refunded` -> `REFUNDED`).

## Configuration

Payment settings live in `src/main/resources/application.yml` and bind to `PaymentProperties`
(`@ConfigurationProperties(prefix = "payment")`). Placeholder values are safe for local
development only; never commit real credentials.

| Environment variable | Default | Purpose |
| --- | --- | --- |
| `PAYMENT_PROVIDER` | `stripe` | Active gateway: `stripe` or `mock` |
| `STRIPE_API_KEY` | `sk_test_placeholder` | Stripe secret API key |
| `STRIPE_WEBHOOK_SECRET` | `whsec_placeholder` | Stripe webhook signing secret |
| `PAYMENT_MOCK_WEBHOOK_SECRET` | `whsec_mock_placeholder` | HMAC secret for mock provider webhooks |
| `PAYMENT_MOCK_INITIAL_STATUS` | `CAPTURED` | Initial status returned by the mock provider |
| `PAYMENT_SUPPORTED_CURRENCIES` | `USD,EUR,GBP,INR,CAD,AUD` | Comma-separated allowlist of supported currencies |

Exactly one `PaymentGateway` implementation is active based on `payment.provider`. The Stripe
gateway initializes without making network calls or requiring a live key at startup.

### Stripe CLI webhook setup

```bash
stripe login
stripe listen --forward-to localhost:4007/api/payments/webhook
```

Copy the `whsec_...` signing secret printed by `stripe listen` and export it locally before
starting the service:

```bash
export PAYMENT_PROVIDER=stripe
export STRIPE_API_KEY=sk_test_...
export STRIPE_WEBHOOK_SECRET=whsec_...
mvn spring-boot:run
```

For mock-provider local runs:

```bash
export PAYMENT_PROVIDER=mock
export PAYMENT_MOCK_WEBHOOK_SECRET=whsec_local_mock
mvn spring-boot:run
```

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

Payment error statuses: `400` validation and invalid webhook signature, `404` unknown payment,
`409` idempotency conflicts and invalid state transitions, `502` payment provider failures.
