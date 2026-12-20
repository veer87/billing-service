# Product Requirements Document: Travel Transactions and Invoicing API

## 1. Objective

Build a small HTTP API that stores structured Navan commerce transactions and creates invoices from stored transactions. The API must preserve type-specific transaction details, prevent duplicate transactions, and save invoices as snapshots that remain unchanged if source transactions are later edited.

This PRD follows the supplied take-home problem statement and fixtures. It does not add broader travel or expense-management features.

## 2. Technology and Local Setup

- Java 21 with Spring Boot and Maven.
- Persistent storage in one of SQLite, PostgreSQL, MySQL, or file-backed H2. Transactions and invoices must survive a process restart. An in-memory-only store is not allowed.
- `ARCHITECTURE.md` names the chosen database and explains why, including how its constraints, transactions, and column types meet the duplicate, snapshot, and list rules.
- Flyway migrations for creating and evolving the schema.
- Docker Compose starts the API and its database with one command: `docker compose up --build`. The compose shape for the chosen engine, including any volume that keeps data across container restarts, is part of that architecture decision.
- HTTP handling, transaction persistence, duplicate handling, and invoice snapshot and rollup logic live in separate reviewable components: `controller`, `service`, and `repository`. One class that owns all of those responsibilities is not a complete solution.
- Monetary values use `BigDecimal`. JSON money values use scale 2. Stored amounts keep at least 4 decimal places of precision. Tax rates keep at least 6 decimal places and are grouping labels; they are not applied again to a base. The column type that provides that precision is recorded with the database decision in `ARCHITECTURE.md`.

## 3. Transactions

### Create

Provide one endpoint for all transaction types:

```http
POST /transactions
```

Every request must include:

- `type`: `flight`, `hotel`, `rail`, or `navan_fee`
- `external_id`
- `currency`
- `occurred_at`
- `total`
- `tax_lines`: separate list of `{ name, rate?, amount }`; may be empty
- `fee_lines`: separate list of `{ name, amount }`; may be empty
- `metadata`: type-specific details listed below

The API returns the stored transaction, including its server-generated ID. Persisting the transaction header, tax lines, fee lines, and metadata must be atomic.

Unknown transaction types and unknown Navan fee kinds return `400 Bad Request`. Do not accept empty metadata for a known transaction type.

### Type-specific metadata

- **Flight:** `origin`, `destination`, `fare`, and `coupons`. Each coupon includes `flight_number`, `from`, `to`, `departure`, and `arrival`; `carrier` is optional.
- **Hotel:** property `name`, `address` with at least `street`, `city`, and `country`, `check_in`, `check_out`, `nights`, and `room_rate_per_night`. Optional `extras` are allowed.
- **Rail:** `legs`, each with `origin`, `destination`, `departure`, and `arrival`; `train_number` and `class` are optional. A journey with a train change has multiple legs within one rail transaction.
- **Navan fee:** `fee_kind`, supporting `trip_fee` and `agent_call_fee`. Optional fields include `description` and `related_external_id`.

### Read, update, delete, and list

- `GET /transactions/{id}` returns the stored transaction, including its metadata, tax lines, and fee lines. Return `404` if it does not exist.
- `PATCH /transactions/{id}` updates supported fields. Return `404` if it does not exist. If it is on any invoice, return `409 Conflict` and persist no changes.
- `DELETE /transactions/{id}` returns `404` if it does not exist. If it is on any invoice, return `409` and delete nothing. Otherwise delete the transaction and its associated tax and fee lines atomically.
- `GET /transactions` returns a database-paginated list. Do not load the full table to paginate in application memory.
  - Query parameters are `limit` and `offset`.
  - An omitted `limit` defaults to 50. A `limit` outside 1–100, including `0` and `1000`, returns `400`.
  - An omitted `offset` defaults to 0. A negative `offset` returns `400`.
  - Pagination uses SQL `LIMIT`/`OFFSET`.
  - The response is `{ items, limit, offset, total }`. `items` are full transaction resources. `total` is a separate count of matching rows.
  - Order is `occurred_at DESC, id DESC`.

## 4. Duplicate Identity

`external_id` must be unique in the database. Two overlapping POST requests with the same external ID must not create two transactions.

Choose one duplicate response behavior and document it:

- Return `409 Conflict` with the existing transaction ID, or
- Return `200 OK` with the existing transaction.

Duplicate detection is based on `external_id`, even if the duplicate request body differs from the original.

## 5. Invoices

### Create and read

- `POST /invoices` accepts one `transaction_id` or multiple `transaction_ids`.
- Load transactions from the database. Return `404` if any requested ID is missing.
- Save a snapshot of each included transaction’s type, total, tax lines, fee lines, and metadata.
- Return `409 Conflict` for mixed currencies.
- Repeated transaction IDs must either return `409` or be deduplicated; document the chosen behavior.
- Calculate totals with decimal-safe arithmetic.
- Return separate invoice-level tax and fee rollups. Document the grouping rule.
- `GET /invoices/{id}` returns the invoice header, transaction snapshots, rollups, currency, and totals.

The invoice must use persisted transaction data when created. Its saved snapshot must not change if a transaction is later edited or deleted.

### Update, delete, and list

- `PATCH /invoices/{id}` replaces the invoice’s transaction IDs and rebuilds the snapshot from the current stored transactions in one atomic write. Return `404` if the invoice or a requested transaction is missing; return `409` for mixed currencies.
- `DELETE /invoices/{id}` deletes the invoice and its snapshot lines, but preserves the transactions.
- `GET /invoices` uses the same `limit` and `offset` contract as `GET /transactions`. An omitted `limit` defaults to 50. A `limit` outside 1–100, including `0` and `1000`, returns `400`. An omitted `offset` defaults to 0. A negative `offset` returns `400`. Pagination uses SQL `LIMIT`/`OFFSET`. The response is `{ items, limit, offset, total }`. `items` are full invoice resources. `total` is a separate count of matching rows. Order is `created_at DESC, id DESC`. Do not load the full table to paginate in application memory.
- Overlapping invoice updates or deletes must remain atomic and must not leave partial snapshot lines.

## 6. Data Model

The database schema must support:

- Transactions with separate tax-line and fee-line tables or equivalent structured persistence.
- Flight origin/destination and coupon data.
- Hotel name and address.
- Multiple rail legs per transaction.
- Navan fee transactions with fee kind.
- Invoice headers and persisted transaction snapshot lines.

JSON storage for type-specific metadata is acceptable if GET returns the complete structure. Document and defend the model choice in `ARCHITECTURE.md`.

## 7. Fixture-Based Expected Invoice

The supplied seed fixture contains **five separate transactions**: a flight, hotel, rail journey, trip fee, and agent call fee. The client creates them separately, then submits their five returned IDs to create one invoice.

Expected totals:

| Included transaction | Amount |
|---|---:|
| Flight | €220.00 |
| Hotel | €331.70 |
| Rail | €94.00 |
| Trip fee | €25.00 |
| Agent call fee | €15.00 |
| **Invoice total** | **€685.70** |

Expected tax rollup: Airport tax €15.00 and VAT at rate `0.07` €21.70.

Expected fee rollup: YQ €25.00 and Booking fee €4.00.

The hotel’s Breakfast extra is hotel metadata; it is not included in the fixture’s transaction fee rollup.

After invoice creation, changing the stored flight total must not change the invoice’s flight contribution of €220.00. An invoice mixing EUR and USD transactions must return `409 Conflict`.

## 8. Persistence and Volume

- Persist transactions and invoices in SQLite, PostgreSQL, MySQL, or file-backed H2. Stored data must survive a process restart.
- Enforce `external_id` uniqueness with a database constraint. Uniqueness, indexes, database pagination, and atomic multi-row writes are required on whichever engine is used.
- Add indexes for transaction and invoice ID lookups, invoice membership checks by transaction ID, and list queries.
- Apply pagination in database queries. Never return an unbounded transaction or invoice list.
- Document in `ARCHITECTURE.md` which database was chosen and why, including how its constraints, transactions, and types meet the duplicate, snapshot, and list rules. Also document what is likely to fail first under concurrent duplicate POSTs, overlapping updates, and large list traffic, and how constraints, transactions, indexes, and pagination address it.

## 9. Required Tests

Automated tests must cover the acceptance criteria from the supplied brief, including:

1. Create and retrieve flight, hotel, rail, trip fee, and agent call fee transactions from the seed payloads.
2. Duplicate external ID handling, including two concurrent POST requests resulting in one stored transaction.
3. Invoice creation from all five transaction IDs with the expected €685.70 total and separate rollups.
4. Invoice snapshot remains unchanged after changing the stored flight total.
5. Mixed-currency invoice returns `409`.
6. PATCH and DELETE of a billed transaction return `409` and leave data unchanged.
7. Invoice deletion removes the invoice but preserves its transactions.
8. Both list endpoints default to 50 items. `limit=1000` and a negative `offset` return `400`.
9. `PATCH /invoices/{id}` replaces the transaction IDs and rebuilds the snapshot from the current stored transactions. A missing transaction ID returns `404` and leaves the invoice unchanged. Mixed currencies return `409` and leave the invoice unchanged.

Use HTTP-level tests where practical. The README must give one command to run the tests.

## 10. Deliverables

- Java/Spring application, configuration for the chosen database, Dockerfile, and Docker Compose setup.
- Flyway migrations.
- Automated tests for the required behavior.
- `README.md` with one-command startup, shutdown and database reset instructions, one test command, and example curls for:
  - each transaction type: flight, hotel, rail, trip fee, and agent call fee
  - duplicate transaction creation
  - transaction get, list, patch, and delete
  - invoice create, get, list, patch, and delete
  - the invoiced-transaction `409` cases for transaction patch and delete
- `ARCHITECTURE.md` explaining the chosen database and why, data modeling, duplicate handling, invoice snapshots, indexes, pagination, and high-volume considerations.

Do not implement authentication, UI, receipt upload, OCR, auto-itemization, PDF generation, payments, live booking integrations, Redis, or Kafka. Invoice lines and rollups are computed from stored transaction data and must not be generated by calling an LLM at invoice create or GET time.