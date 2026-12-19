---
name: Transaction Invoice API
overview: Schema, Compose, and README are in place on the Spring Boot 4.2 / Java 21 app. Remaining work is the transaction and invoice API and the HTTP tests. Money lines stay relational; type-specific metadata and invoice copies are snapshotted so later edits cannot change a billed invoice.
todos:
  - id: deps-config
    content: Add Postgres, Flyway, and Testcontainers dependencies plus Jackson and datasource config
    status: completed
  - id: schema
    content: "Write V1 Flyway migration: transactions, tax/fee lines, invoices, snapshot lines, unique external_id, non-unique transaction_id index, list indexes"
    status: completed
  - id: transactions
    content: Implement transaction create/get/list/patch/delete with typed metadata, row locks, atomic lines, and 409 on duplicate external_id or when any snapshot references the row
    status: pending
  - id: invoices
    content: Implement invoice create/get/list/patch/delete with currency checks, snapshot copy, rollups, and row locks
    status: pending
  - id: runtime-docs
    content: Add Dockerfile, Compose with named volume, README curls/commands, and ARCHITECTURE.md
    status: completed
  - id: tests
    content: Add HTTP tests from the supplied seed fixtures, including the duplicate-flight race, invoice PATCH rollback, invoice pagination, full GET round-trips, and unbilled update/delete
    status: pending
isProject: false
---

# Travel Transactions and Invoicing API

Schema, Docker, and the README are already in the repo. The entry point is [BillingServiceApplication.java](src/main/java/com/navan/billingservice/BillingServiceApplication.java) in `com.navan.billingservice`. Remaining work is the transaction and invoice HTTP API and the acceptance tests. Column-level modelling, class relationships, write sequences, and failure cases are in [ARCHITECTURE.md](ARCHITECTURE.md). No auth, UI, Redis, or Kafka.

## Architecture

Layered request flow: controller validates HTTP input, a transactional service enforces business rules, JPA repositories persist, and `@RestControllerAdvice` maps failures to status codes.

```mermaid
flowchart LR
  Client --> TxnController
  Client --> InvoiceController
  TxnController --> TxnService
  InvoiceController --> InvoiceService
  TxnService --> TxnRepo
  TxnService --> LineRepos
  InvoiceService --> TxnRepo
  InvoiceService --> InvoiceRepo
  InvoiceService --> SnapshotRepos
  TxnRepo --> Postgres
  LineRepos --> Postgres
  SnapshotRepos --> Postgres
```

**Duplicate `external_id` returns `409 Conflict`** with the existing transaction id, including when the second body differs (the supplied duplicate flight payload has the same external id and different coupons). The stored row is not updated. A `200` would hide that difference. The unique constraint on `external_id` is the guard. Two concurrent posts leave one stored row.

Do not catch a unique violation and select the existing row inside the same PostgreSQL transaction. A unique violation aborts that transaction, and a follow-up query then fails. Insert the header, including `metadata`, with `INSERT ... ON CONFLICT (external_id) DO NOTHING RETURNING id`. `metadata` is a `NOT NULL` column on `transactions`, not a child row. If the insert returns no id, the statement did not abort the transaction, so select the existing id and return `409` without writing tax lines or fee lines. Insert tax lines and fee lines only after the header insert returns a new id.

**Repeated transaction ids in one invoice request return `409`.** Same id twice is a client error, not something to silently collapse.

**`POST /invoices` and `PATCH /invoices/{id}` accept either `transaction_id` or `transaction_ids`.** One id may be sent as `transaction_id`. Several ids are sent as `transaction_ids`. If both fields are present, if neither is present, or if the list is empty, return `400`. The service normalizes the accepted field to `List<UUID>`.

**List `limit` outside 1–100 returns `400`.** That includes `0` and `1000`. Omitted `limit` defaults to 50. Omitted `offset` defaults to 0. A negative `offset` returns `400`. Order is `occurred_at DESC, id DESC` for transactions and `created_at DESC, id DESC` for invoices, in SQL (`LIMIT`/`OFFSET`), never an in-memory page of the full table. `items` are full resources, the same shape as the single-resource GET. `total` is a separate `COUNT(*)`, not the page length.

## Data model

Seven tables. Money lines and invoice membership are relational. Type-specific details live in a JSONB document on the transaction and are copied onto the invoice snapshot. Hibernate 6 `@JdbcTypeCode(SqlTypes.JSON)` maps that document.

```mermaid
erDiagram
  transactions ||--o{ transaction_tax_lines : "has"
  transactions ||--o{ transaction_fee_lines : "has"
  transactions ||--o{ invoice_transaction_snapshots : "billed on"
  invoices ||--|{ invoice_transaction_snapshots : "contains"
  invoice_transaction_snapshots ||--o{ invoice_tax_lines : "copied tax"
  invoice_transaction_snapshots ||--o{ invoice_fee_lines : "copied fee"
```

Live transaction rows and invoice snapshot rows are separate. Editing or deleting a transaction does not update snapshot columns. `GET /invoices/{id}` reads the snapshot graph.

### transactions

One row per stored commerce event. Identity is the server UUID. Client identity is `external_id`.

- `id` UUID PK, generated by the database
- `external_id` VARCHAR(255) NOT NULL, unique
- `type` VARCHAR(32) NOT NULL, check in `flight`, `hotel`, `rail`, `navan_fee`
- `currency` CHAR(3) NOT NULL
- `occurred_at` TIMESTAMPTZ NOT NULL
- `total` NUMERIC(19,4) NOT NULL
- `metadata` JSONB NOT NULL, shape depends on `type`, never an empty object
- `created_at` TIMESTAMPTZ NOT NULL
- `updated_at` TIMESTAMPTZ NOT NULL

Indexes: unique `external_id`; `(occurred_at DESC, id DESC)` for list queries.

### transaction_tax_lines

Zero or more tax rows owned by one transaction. Deleted with the transaction (`ON DELETE CASCADE`).

- `id` UUID PK
- `transaction_id` UUID NOT NULL FK → `transactions.id`
- `line_order` INT NOT NULL, preserves request order
- `name` VARCHAR(255) NOT NULL
- `rate` NUMERIC(12,6) NULL
- `amount` NUMERIC(19,4) NOT NULL
- unique `(transaction_id, line_order)`

### transaction_fee_lines

Zero or more fee rows owned by one transaction. Same cascade and ordering as tax lines.

- `id` UUID PK
- `transaction_id` UUID NOT NULL FK → `transactions.id` ON DELETE CASCADE
- `line_order` INT NOT NULL
- `name` VARCHAR(255) NOT NULL
- `amount` NUMERIC(19,4) NOT NULL
- unique `(transaction_id, line_order)`

Hotel extras are not fee rows. They stay inside `metadata`.

### invoices

Invoice header. Totals are stored so list and get do not re-sum transactions. Currency is the single currency of every included transaction at write time.

- `id` UUID PK
- `currency` CHAR(3) NOT NULL
- `total` NUMERIC(19,4) NOT NULL, sum of snapshot totals
- `created_at` TIMESTAMPTZ NOT NULL
- `updated_at` TIMESTAMPTZ NOT NULL

Index: `(created_at DESC, id DESC)` for `GET /invoices`.

A valid invoice has at least one snapshot. The service enforces that because the header is inserted before its children.

### invoice_transaction_snapshots

Frozen copy of one transaction as it was when the invoice was created or last replaced. This is the membership record used to block edits of a billed transaction.

There is one invoice state. A snapshot is not a draft invoice, and there is no later finalization step. `POST /invoices` creates the invoice and its copies together. `GET /invoices/{id}` reads those copies. `PATCH /invoices/{id}` keeps that same invoice id. It deletes every snapshot that belonged to it and inserts a new snapshot for each id in the request, copied from those transactions as stored at patch time. The request may send `transaction_id` or `transaction_ids`, not both, and not an empty list (`400`). The new list replaces the old one. Omitted ids leave the invoice; there is no merge. If no other snapshot still points at a dropped transaction, a later `PATCH` or `DELETE` of that transaction succeeds. `created_at` stays. `currency`, `total`, and `updated_at` are recalculated. A missing id returns `404`. A mixed currency or a repeated id returns `409`, with the previous snapshots left in place. A transaction may be snapshotted on more than one invoice. `PATCH` deletes this invoice's own snapshots before inserting the replacement, so a transaction already on this invoice is copied again from its current stored row. The live `transactions` row stays the source record; each snapshot is that invoice's own copy of type, total, metadata, tax lines, and fee lines. That copy stays at the flight contribution of `220.00` even if `transactions.total` is later changed in the database. The billed `PATCH` endpoint cannot be that writer: it returns `409`. While any snapshot points at a transaction, `PATCH` and `DELETE` of that transaction return `409`.

- `id` UUID PK
- `invoice_id` UUID NOT NULL FK → `invoices.id` ON DELETE CASCADE
- `transaction_id` UUID NOT NULL FK → `transactions.id` ON DELETE RESTRICT
- `position` INT NOT NULL, order of ids in the request
- `type` VARCHAR(32) NOT NULL, copied
- `total` NUMERIC(19,4) NOT NULL, copied
- `metadata` JSONB NOT NULL, copied
- unique `(invoice_id, position)`
- index `(transaction_id)` — membership check for "does any snapshot reference this transaction?" No unique constraint on `transaction_id`. The brief allows one transaction on more than one invoice.

Cardinality: one invoice has many snapshots. One transaction has zero snapshots while unbilled and one snapshot per invoice that includes it. Each snapshot belongs to exactly one invoice and exactly one transaction.

`ON DELETE RESTRICT` keeps a transaction row while any snapshot still points at it. Invoice delete removes snapshots first via cascade from `invoices`, which then frees the transaction.

### invoice_tax_lines and invoice_fee_lines

Copies of the live tax and fee lines at invoice write time. They hang off the snapshot, not off the live transaction, so a later line edit cannot change the invoice.

- `id` UUID PK
- `snapshot_id` UUID NOT NULL FK → `invoice_transaction_snapshots.id` ON DELETE CASCADE
- `line_order` INT NOT NULL
- `name` VARCHAR(255) NOT NULL
- `amount` NUMERIC(19,4) NOT NULL
- tax lines also have `rate` NUMERIC(12,6) NULL
- unique `(snapshot_id, line_order)` on each table

Rollups are computed on read from these copy rows: tax grouped by `(name, rate)`, fees grouped by `name`, amounts summed with `BigDecimal`. A null `rate` is its own group. The rate is a grouping label. It is not reapplied to a base. The invoice `total` is the sum of snapshot totals only (`220.00 + 331.70 + 94.00 + 25.00 + 15.00 = 685.70`). Rollup amounts are not added to that total again.

### Relationship rules

- Transaction → tax lines: one-to-many, composition, cascade delete.
- Transaction → fee lines: one-to-many, composition, cascade delete.
- Invoice → snapshots: one-to-many, composition, cascade delete.
- Transaction → snapshots: one-to-many. An unbilled transaction has none. Each invoice that includes it has its own snapshot. Restrict delete of the transaction while any snapshot remains. Snapshot columns are independent of later updates to that transaction.
- Snapshot → invoice tax lines: one-to-many, composition, cascade delete.
- Snapshot → invoice fee lines: one-to-many, composition, cascade delete.
- No foreign key from `metadata.related_external_id` to another transaction. That field is an optional string inside the Navan fee document.

Invoice create and `PATCH /invoices/{id}` copy header fields, `metadata`, tax lines, and fee lines into the snapshot tables in one database transaction, then set `invoices.total` and `invoices.currency`. `PATCH` deletes the previous snapshot rows (and their copied lines) and inserts the new set before commit.

### Metadata documents

Stored in `transactions.metadata` and copied into `invoice_transaction_snapshots.metadata`. Not separate tables, because each type has a different shape and the API always returns the whole document.

- **flight:** `origin`, `destination`, `fare`, `coupons[]`. Each coupon has `flight_number`, `from`, `to`, `departure`, `arrival`, and optional `carrier`.
- **hotel:** `name`, `address` (`street`, `city`, `country`, further address fields stored and returned), `check_in`, `check_out`, `nights`, `room_rate_per_night`, optional `extras`. Each extra has `name` and, when sent, `amount`. A submitted breakfast amount is stored and returned, and it stays out of the fee rollup.
- **rail:** `legs[]`. Each leg has `origin`, `destination`, `departure`, `arrival`, and optional `train_number` and `class`. One rail transaction holds every leg of a journey with a train change.
- **navan_fee:** `fee_kind` (`trip_fee` or `agent_call_fee`), optional `description` and `related_external_id`.

Unknown `type`, unknown `fee_kind`, or empty metadata is rejected with `400` before insert. Required fields are checked on the typed records, then the submitted metadata object is stored. Extra address properties and an extra's `amount`, when the client sent them, are part of that object and are returned by GET. A closed record must not be the only stored form if that would drop those properties. JSON property names are snake_case. All amounts are `BigDecimal` / `NUMERIC(19,4)`. Shapes and the class sketch are in [ARCHITECTURE.md](ARCHITECTURE.md).

The PRD states the invoice total as 685.70 EUR, with Airport tax 15.00, VAT at rate 0.07 of 21.70, YQ 25.00, and Booking fee 4.00. Tests assert the values in the supplied seed files. Hotel breakfast stays in hotel `extras`, including its `amount` when present, so it is absent from fee lines and from the fee rollup.

`PATCH /transactions/{id}` may change `currency`, `occurred_at`, `total`, `tax_lines`, `fee_lines`, and `metadata`. It does not change `type` or `external_id`. An omitted field stays. A present `tax_lines` or `fee_lines` array replaces that collection, including `[]`. A present `metadata` object replaces the document. If any snapshot references the id, return `409` and write nothing. `DELETE` uses the same guard, then deletes the transaction and its tax and fee lines. Transaction and invoice `DELETE` return `204` with no body.

**Currency:** one currency per invoice, taken from the transactions. Any mix → `409`.

## Class model

Java field names are camelCase. Jackson snake_case maps them to the sample JSON. Money is `BigDecimal`. Identifiers are `UUID`. Metadata records are not entities; Jackson writes them into the `metadata` JSONB column, and the sibling `type` column selects which record to read back.

```mermaid
classDiagram
  class Transaction {
    UUID id
    String externalId
    TransactionType type
    String currency
    Instant occurredAt
    BigDecimal total
    TransactionMetadata metadata
    Instant createdAt
    Instant updatedAt
  }
  class TransactionTaxLine {
    UUID id
    int lineOrder
    String name
    BigDecimal rate
    BigDecimal amount
  }
  class TransactionFeeLine {
    UUID id
    int lineOrder
    String name
    BigDecimal amount
  }
  class Invoice {
    UUID id
    String currency
    BigDecimal total
    Instant createdAt
    Instant updatedAt
  }
  class InvoiceTransactionSnapshot {
    UUID id
    int position
    TransactionType type
    BigDecimal total
    TransactionMetadata metadata
  }
  class InvoiceTaxLine {
    UUID id
    int lineOrder
    String name
    BigDecimal rate
    BigDecimal amount
  }
  class InvoiceFeeLine {
    UUID id
    int lineOrder
    String name
    BigDecimal amount
  }
  class TransactionMetadata {
    <<sealed>>
  }
  class FlightMetadata
  class HotelMetadata
  class RailMetadata
  class NavanFeeMetadata

  Transaction "1" --> "*" TransactionTaxLine : taxLines
  Transaction "1" --> "*" TransactionFeeLine : feeLines
  Invoice "1" --> "*" InvoiceTransactionSnapshot : snapshots
  Transaction "1" --> "*" InvoiceTransactionSnapshot : snapshots
  InvoiceTransactionSnapshot "1" --> "*" InvoiceTaxLine : taxLines
  InvoiceTransactionSnapshot "1" --> "*" InvoiceFeeLine : feeLines
  Transaction --> TransactionMetadata
  InvoiceTransactionSnapshot --> TransactionMetadata
  TransactionMetadata <|-- FlightMetadata
  TransactionMetadata <|-- HotelMetadata
  TransactionMetadata <|-- RailMetadata
  TransactionMetadata <|-- NavanFeeMetadata
```

### Entities

Package `com.navan.billingservice.transaction` and `com.navan.billingservice.invoice`. Each concrete line class extends a `@MappedSuperclass` that holds the shared columns. The parent association lives only on the concrete class.

- `TaxLineRecord`: `id`, `lineOrder`, `name`, nullable `rate`, `amount`
- `FeeLineRecord`: `id`, `lineOrder`, `name`, `amount`
- `TransactionTaxLine extends TaxLineRecord`, `@ManyToOne Transaction transaction`
- `TransactionFeeLine extends FeeLineRecord`, `@ManyToOne Transaction transaction`
- `InvoiceTaxLine extends TaxLineRecord`, `@ManyToOne InvoiceTransactionSnapshot snapshot`
- `InvoiceFeeLine extends FeeLineRecord`, `@ManyToOne InvoiceTransactionSnapshot snapshot`

`Transaction`

- `@OneToMany(mappedBy = "transaction", cascade = ALL, orphanRemoval = true)` `taxLines` and `feeLines`, ordered by `lineOrder`
- `@JdbcTypeCode(SqlTypes.JSON)` `metadata`, stored as the submitted object after required-field checks
- `type` stored as the enum name in lowercase (`flight`, `hotel`, `rail`, `navan_fee`)

`Invoice`

- `@OneToMany(mappedBy = "invoice", cascade = ALL, orphanRemoval = true)` `snapshots`, ordered by `position`
- `currency` and `total` set by `InvoiceService` from the snapshots in the same transaction

`InvoiceTransactionSnapshot`

- `@ManyToOne Invoice invoice`. An invoice has many snapshots, one per included transaction
- `@ManyToOne(optional = false) Transaction transaction` with a non-unique index on `transaction_id` and no cascade. One transaction can be referenced by snapshots on many invoices. Deleting an invoice deletes only that invoice's snapshots. Deleting a transaction is refused while any snapshot still references it. `PATCH` or `DELETE` of the transaction returns `409` in that case
- Copied `type`, `total`, and `metadata` are columns on this class, independent of later changes to `Transaction`

### Metadata records

Package `com.navan.billingservice.transaction.metadata`. A sealed interface, implemented by records. No `@Entity`. Required fields are validated on these records. The JSONB column stores the submitted object after that check, so additional address properties and an extra's `amount` survive `GET`. See [ARCHITECTURE.md](ARCHITECTURE.md).

- `TransactionMetadata` permits `FlightMetadata`, `HotelMetadata`, `RailMetadata`, `NavanFeeMetadata`
- `FlightMetadata(String origin, String destination, BigDecimal fare, List<Coupon> coupons)`
- `Coupon(String flightNumber, String carrier, String from, String to, Instant departure, Instant arrival)` — `carrier` nullable
- `HotelMetadata(String name, Address address, LocalDate checkIn, LocalDate checkOut, int nights, BigDecimal roomRatePerNight, List<HotelExtra> extras)`
- `Address(String street, String city, String country)` — `street`, `city`, and `country` are required. Further address properties on the submitted object are stored and returned.
- `HotelExtra(String name, BigDecimal amount)` — `amount` is optional on the wire. When the client sends it, it is stored and returned. Dropping a submitted amount fails the round-trip. Breakfast stays out of fee lines and the fee rollup.
- `RailMetadata(List<RailLeg> legs)`
- `RailLeg(String origin, String destination, Instant departure, Instant arrival, String trainNumber, String travelClass)` — `trainNumber` and `travelClass` nullable. `travelClass` serializes as JSON `class`
- `NavanFeeMetadata(FeeKind feeKind, String description, String relatedExternalId)` — description and related id nullable

`TransactionType`: `FLIGHT`, `HOTEL`, `RAIL`, `NAVAN_FEE`. `FeeKind`: `TRIP_FEE`, `AGENT_CALL_FEE`.

`metadata` on the request is a JSON object with no type tag inside it. `MetadataMapper` switches on the request `type` and checks that object against `FlightMetadata`, `HotelMetadata`, `RailMetadata`, or `NavanFeeMetadata`. Unknown `type`, unknown `fee_kind`, a failed conversion, or an invalid class returns `400` before insert. The submitted object is what is written to the JSONB column, so extra address properties and a submitted extra `amount` are not dropped. On read, the stored `type` column selects the matching class for validation, and `GET` returns the stored object, including nested coupons, address, extras with `amount` when it was sent, and rail legs.

### API records

Package `com.navan.billingservice.web`. Separate from the entities so the HTTP shape can add ids and rollups without exposing JPA associations.

- `CreateTransactionRequest` — `type`, `externalId`, `currency`, `occurredAt`, `total`, `taxLines`, `feeLines`, `metadata`
- `UpdateTransactionRequest` — optional `currency`, `occurredAt`, `total`, `taxLines`, `feeLines`, `metadata`. An omitted property stays. `type` and `externalId` are not supported; sending either returns `400`.
- `TaxLineRequest` / `FeeLineRequest` — line fields without ids
- `TransactionResponse` — persisted transaction, including `id`, lines, `metadata`, `createdAt`, `updatedAt`
- `CreateInvoiceRequest` — either `transactionId` or `transactionIds`, normalized to `List<UUID>`
- `InvoiceResponse` — `id`, `currency`, `total`, `List<InvoiceTransactionResponse> transactions`, `taxRollups`, `feeRollups`, timestamps
- `InvoiceTransactionResponse` — `transactionId`, `position`, `type`, `total`, `taxLines`, `feeLines`, `metadata`
- `RollupResponse` — `name`, nullable `rate`, `amount`
- `PageResponse<T>` — `items`, `limit`, `offset`, `total`
- `ApiError` — `error`, optional `existingId` for a duplicate `external_id`

## Concurrency and volume

Document this in [ARCHITECTURE.md](ARCHITECTURE.md):

- Concurrent duplicate POSTs: `INSERT ... ON CONFLICT (external_id) DO NOTHING`, with `metadata` included in that insert, so one transaction wins and the other reads the existing id after a non-aborted statement. The response is `409` with that id. No tax or fee lines are written for the loser, and the stored row is not updated. The lookup does not run inside an aborted transaction.
- Invoice create locks the referenced transaction rows with `SELECT … FOR UPDATE` before reading them and writing snapshots. Invoice patch locks the invoice row, then those transaction rows, then replaces snapshots. Both lock transaction ids in sorted order. The snapshot delete and insert commit or roll back together.
- Transaction patch and delete lock that transaction row before checking for any snapshot that references it. If one exists, return `409` and write nothing. The membership check sees a stable row because the invoice path holds the same row lock while copying it.
- Large lists: SQL `LIMIT`/`OFFSET` with the `(occurred_at, id)` index. Deep offsets are the first thing that gets slow; the response stays bounded. Keyset pagination can replace offset later without an API redesign of the row shape.

## API errors

- `400` validation, unknown type or fee kind, empty metadata, bad `limit` (including `0` and `1000`), negative `offset`, empty invoice member list, or both `transaction_id` and `transaction_ids` sent together
- `404` missing transaction or invoice, or any missing id in an invoice write
- `409` duplicate `external_id` (body includes existing id; stored row is not updated), billed transaction mutation while any snapshot references it, mixed currency, repeated ids in one invoice request

## Sample requests and responses

The JSON in this section is illustrative. It shows the request and response shapes. Acceptance tests and expected invoice numbers load the supplied seed payloads, copied into `src/test/resources/fixtures/`. Those files are the source for totals, rollups, the breakfast extra amount, and the duplicate flight body whose external id matches an existing flight while its coupons differ. The workspace does not contain those seed files yet; implementation adds them from the brief and does not treat the samples below as the seed.

Snake_case JSON. Money fields are JSON numbers with scale 2, parsed as `BigDecimal`. `201` on create, `200` on read and patch. The illustrative totals below sum to `685.70`. Breakfast stays in hotel `extras` and, in the real fixture, keeps its amount.

`GET /transactions/{id}` returns the same body as create. `GET /invoices/{id}` returns the same body as invoice create.

### Flight — `POST /transactions`

```json
{
  "type": "flight",
  "external_id": "flt-1001",
  "currency": "EUR",
  "occurred_at": "2026-03-01T08:30:00Z",
  "total": 220.00,
  "tax_lines": [
    { "name": "Airport tax", "amount": 15.00 }
  ],
  "fee_lines": [
    { "name": "YQ", "amount": 25.00 }
  ],
  "metadata": {
    "origin": "DUB",
    "destination": "LHR",
    "fare": 180.00,
    "coupons": [
      {
        "flight_number": "EI152",
        "carrier": "EI",
        "from": "DUB",
        "to": "LHR",
        "departure": "2026-03-15T07:40:00Z",
        "arrival": "2026-03-15T09:05:00Z"
      }
    ]
  }
}
```

`201` response adds the server id and timestamps. Fare `180.00` + airport tax `15.00` + YQ `25.00` = total `220.00`.

```json
{
  "id": "11111111-1111-4111-8111-111111111111",
  "type": "flight",
  "external_id": "flt-1001",
  "currency": "EUR",
  "occurred_at": "2026-03-01T08:30:00Z",
  "total": 220.00,
  "tax_lines": [
    { "name": "Airport tax", "amount": 15.00 }
  ],
  "fee_lines": [
    { "name": "YQ", "amount": 25.00 }
  ],
  "metadata": {
    "origin": "DUB",
    "destination": "LHR",
    "fare": 180.00,
    "coupons": [
      {
        "flight_number": "EI152",
        "carrier": "EI",
        "from": "DUB",
        "to": "LHR",
        "departure": "2026-03-15T07:40:00Z",
        "arrival": "2026-03-15T09:05:00Z"
      }
    ]
  },
  "created_at": "2026-03-20T10:00:00Z",
  "updated_at": "2026-03-20T10:00:00Z"
}
```

A second `POST` with the same `external_id` returns `409`:

```json
{
  "error": "duplicate_external_id",
  "existing_id": "11111111-1111-4111-8111-111111111111"
}
```

### Hotel — `POST /transactions`

Room `155.00` × 2 nights = `310.00`, plus VAT `21.70`, equals total `331.70`. Breakfast is metadata only. This illustrative extra omits `amount`. When a client sends `amount`, GET returns it and the fee rollup still excludes it.

```json
{
  "type": "hotel",
  "external_id": "htl-2001",
  "currency": "EUR",
  "occurred_at": "2026-03-15T15:00:00Z",
  "total": 331.70,
  "tax_lines": [
    { "name": "VAT", "rate": 0.07, "amount": 21.70 }
  ],
  "fee_lines": [],
  "metadata": {
    "name": "Hotel Bristol",
    "address": {
      "street": "1 Place Vendome",
      "city": "Paris",
      "country": "FR"
    },
    "check_in": "2026-03-15",
    "check_out": "2026-03-17",
    "nights": 2,
    "room_rate_per_night": 155.00,
    "extras": [
      { "name": "Breakfast" }
    ]
  }
}
```

`201` body is that document plus `id` `22222222-2222-4222-8222-222222222222` and timestamps.

### Rail — `POST /transactions`

Two legs are one rail transaction. Booking fee `4.00` is included in total `94.00`.

```json
{
  "type": "rail",
  "external_id": "rail-3001",
  "currency": "EUR",
  "occurred_at": "2026-03-16T09:00:00Z",
  "total": 94.00,
  "tax_lines": [],
  "fee_lines": [
    { "name": "Booking fee", "amount": 4.00 }
  ],
  "metadata": {
    "legs": [
      {
        "origin": "Paris",
        "destination": "Lyon",
        "departure": "2026-03-18T08:00:00Z",
        "arrival": "2026-03-18T10:00:00Z",
        "train_number": "TGV6601",
        "class": "standard"
      },
      {
        "origin": "Lyon",
        "destination": "Marseille",
        "departure": "2026-03-18T10:40:00Z",
        "arrival": "2026-03-18T12:10:00Z",
        "train_number": "TGV6615",
        "class": "standard"
      }
    ]
  }
}
```

`201` adds `id` `33333333-3333-4333-8333-333333333333`.

### Navan fees — `POST /transactions`

```json
{
  "type": "navan_fee",
  "external_id": "fee-4001",
  "currency": "EUR",
  "occurred_at": "2026-03-01T08:00:00Z",
  "total": 25.00,
  "tax_lines": [],
  "fee_lines": [],
  "metadata": {
    "fee_kind": "trip_fee",
    "description": "Trip fee",
    "related_external_id": "flt-1001"
  }
}
```

`201` adds `id` `44444444-4444-4444-8444-444444444444`.

```json
{
  "type": "navan_fee",
  "external_id": "fee-4002",
  "currency": "EUR",
  "occurred_at": "2026-03-02T11:00:00Z",
  "total": 15.00,
  "tax_lines": [],
  "fee_lines": [],
  "metadata": {
    "fee_kind": "agent_call_fee",
    "description": "Agent call fee"
  }
}
```

`201` adds `id` `55555555-5555-4555-8555-555555555555`.

### List — `GET /transactions?limit=50&offset=0`

```json
{
  "items": [],
  "limit": 50,
  "offset": 0,
  "total": 5
}
```

`items` holds full transaction objects, the same shape as `GET /transactions/{id}`, ordered by `occurred_at DESC, id DESC`. `GET /invoices` uses the same envelope with invoice objects.

### Invoice — `POST /invoices`

A single member may be sent as `transaction_id` instead of a one-element `transaction_ids` array. Both fields together, or an empty list, is `400`.

```json
{
  "transaction_ids": [
    "11111111-1111-4111-8111-111111111111",
    "22222222-2222-4222-8222-222222222222",
    "33333333-3333-4333-8333-333333333333",
    "44444444-4444-4444-8444-444444444444",
    "55555555-5555-4555-8555-555555555555"
  ]
}
```

`201` response. `transactions` are snapshots: copied type, total, metadata, tax lines, and fee lines. `total` is `220.00 + 331.70 + 94.00 + 25.00 + 15.00`. Rollups come from the copied lines only.

```json
{
  "id": "66666666-6666-4666-8666-666666666666",
  "currency": "EUR",
  "total": 685.70,
  "transactions": [
    {
      "transaction_id": "11111111-1111-4111-8111-111111111111",
      "position": 0,
      "type": "flight",
      "total": 220.00,
      "tax_lines": [{ "name": "Airport tax", "amount": 15.00 }],
      "fee_lines": [{ "name": "YQ", "amount": 25.00 }],
      "metadata": {
        "origin": "DUB",
        "destination": "LHR",
        "fare": 180.00,
        "coupons": [
          {
            "flight_number": "EI152",
            "carrier": "EI",
            "from": "DUB",
            "to": "LHR",
            "departure": "2026-03-15T07:40:00Z",
            "arrival": "2026-03-15T09:05:00Z"
          }
        ]
      }
    },
    {
      "transaction_id": "22222222-2222-4222-8222-222222222222",
      "position": 1,
      "type": "hotel",
      "total": 331.70,
      "tax_lines": [{ "name": "VAT", "rate": 0.07, "amount": 21.70 }],
      "fee_lines": [],
      "metadata": {
        "name": "Hotel Bristol",
        "address": { "street": "1 Place Vendome", "city": "Paris", "country": "FR" },
        "check_in": "2026-03-15",
        "check_out": "2026-03-17",
        "nights": 2,
        "room_rate_per_night": 155.00,
        "extras": [{ "name": "Breakfast" }]
      }
    },
    {
      "transaction_id": "33333333-3333-4333-8333-333333333333",
      "position": 2,
      "type": "rail",
      "total": 94.00,
      "tax_lines": [],
      "fee_lines": [{ "name": "Booking fee", "amount": 4.00 }],
      "metadata": {
        "legs": [
          {
            "origin": "Paris",
            "destination": "Lyon",
            "departure": "2026-03-18T08:00:00Z",
            "arrival": "2026-03-18T10:00:00Z",
            "train_number": "TGV6601",
            "class": "standard"
          },
          {
            "origin": "Lyon",
            "destination": "Marseille",
            "departure": "2026-03-18T10:40:00Z",
            "arrival": "2026-03-18T12:10:00Z",
            "train_number": "TGV6615",
            "class": "standard"
          }
        ]
      }
    },
    {
      "transaction_id": "44444444-4444-4444-8444-444444444444",
      "position": 3,
      "type": "navan_fee",
      "total": 25.00,
      "tax_lines": [],
      "fee_lines": [],
      "metadata": {
        "fee_kind": "trip_fee",
        "description": "Trip fee",
        "related_external_id": "flt-1001"
      }
    },
    {
      "transaction_id": "55555555-5555-4555-8555-555555555555",
      "position": 4,
      "type": "navan_fee",
      "total": 15.00,
      "tax_lines": [],
      "fee_lines": [],
      "metadata": {
        "fee_kind": "agent_call_fee",
        "description": "Agent call fee"
      }
    }
  ],
  "tax_rollups": [
    { "name": "Airport tax", "amount": 15.00 },
    { "name": "VAT", "rate": 0.07, "amount": 21.70 }
  ],
  "fee_rollups": [
    { "name": "YQ", "amount": 25.00 },
    { "name": "Booking fee", "amount": 4.00 }
  ],
  "created_at": "2026-03-20T12:00:00Z",
  "updated_at": "2026-03-20T12:00:00Z"
}
```

`PATCH /invoices/{id}` sends `transaction_id` or `transaction_ids` and returns this shape rebuilt from the transactions as stored at patch time. After `transactions.total` for the flight is changed with SQL, this invoice response still shows the flight snapshot at `220.00`. `PATCH /transactions/{id}` on that billed flight returns `409` and does not change the stored total.

## Project layout

Under `com.navan.billingservice`:

- `web` — `TransactionController`, `InvoiceController`, request/response records, `ApiExceptionHandler`
- `transaction` — entity, tax/fee entities, repositories, `TransactionService`
- `invoice` — invoice and snapshot entities, repositories, `InvoiceService` (totals and rollups)
- `config` — Jackson snake_case and `BigDecimal` plain encoding

Flyway: [src/main/resources/db/migration/V1__init.sql](src/main/resources/db/migration/V1__init.sql).

Dependencies added to [pom.xml](pom.xml): PostgreSQL driver, Flyway (core + PostgreSQL), and Testcontainers (JUnit + PostgreSQL) with Spring Boot’s `@ServiceConnection`. Tests hit a real Postgres so JSONB and unique constraints match production. No H2.

## Runtime

- [Dockerfile](Dockerfile): multi-stage Maven build, Java 21 runtime.
- [compose.yaml](compose.yaml): `api` + `postgres:16`, named volume `pgdata`, app waits on DB health, datasource URL via environment.
- [README.md](README.md): `docker compose up --build`, `docker compose down`, `docker compose down -v` to reset, `./mvnw test`, and curls for create/get/list/patch/delete transaction and create/get/patch/delete/list invoice.
- [src/main/resources/application.properties](src/main/resources/application.properties): local datasource defaults, Flyway enabled, Jackson settings.

## Tests

HTTP tests (`@SpringBootTest` random port + Testcontainers) load the supplied seed payloads from `src/test/resources/fixtures/`. Expected invoice total, tax rollup, and fee rollup are asserted from that seed, not from the illustrative samples in this plan.

PRD cases:

1. Create and `GET` each seed transaction: flight, hotel, rail, trip fee, and agent call fee. The hotel `GET` still contains the breakfast extra amount.
2. Duplicate external id, using the supplied duplicate flight payload (same external id, different coupons). Two concurrent POSTs leave one stored transaction, and the loser returns `409` with that id.
3. Invoice from all five seed ids, with the seed total and separate tax and fee rollups.
4. After `transactions.total` for the billed flight is changed with SQL, `GET /invoices/{id}` still shows the flight snapshot at `220.00` and the invoice total at `685.70`. The API is not the writer for that update.
5. Mixed-currency invoice returns `409`.
6. `PATCH` and `DELETE` of a billed transaction return `409` and leave both the transaction and the snapshot unchanged.
7. Invoice delete removes the invoice and its snapshots and preserves the transactions. A member that is not on any remaining invoice can then be patched or deleted. `PATCH /invoices/{id}` that omits a member drops that snapshot; if no other invoice still references the transaction, a later patch or delete of it succeeds.
8. Transaction list defaults to 50. `limit=1000` and `limit=0` return `400`. A negative `offset` returns `400`.

Additional cases:

- `PATCH /invoices/{id}` replaces the snapshot set and keeps the invoice id. A failing patch (missing transaction id, mixed currency, or repeated id) rolls back, so the previous snapshots and header total remain.
- `GET /invoices` is paginated in the database, default 50, and `limit=1000` returns `400`. `items` are full invoice resources. `total` is a `COUNT(*)`.
- `PATCH` and `DELETE` of an unbilled transaction succeed and, for patch, round-trip the updated fields.
- Create or patch may place one transaction on a second invoice. A later edit of that transaction still returns `409` while either snapshot remains.