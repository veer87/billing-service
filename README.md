# Billing service

HTTP API for Navan travel transactions and invoices. Transactions are stored in PostgreSQL. An invoice copies those rows into snapshots, so a later edit does not change a billed invoice.

Java 21, Spring Boot, Flyway, and PostgreSQL 16.

## Prerequisites

`docker compose up` needs Docker. The image compiles with `eclipse-temurin:21-jdk` and runs with `eclipse-temurin:21-jre`. Running outside Docker needs Java 21 and the Maven wrapper, `./mvnw`.

Compose publishes the API on port `8080`. It does not publish PostgreSQL. Inside the Compose network the database is `postgres:5432`.

Compose sets these local development defaults, which match [application.yml](src/main/resources/application.yml):

| Variable | Local value |
| --- | --- |
| `SPRING_DATASOURCE_URL` | `jdbc:postgresql://postgres:5432/billing` |
| `SPRING_DATASOURCE_USERNAME` | `billing` |
| `SPRING_DATASOURCE_PASSWORD` | `billing` |

Override those three variables outside this local setup. The API has no separate configuration file beyond those variables and `application.yml`.

## Run

Start the API and the database:

```bash
docker compose up --build
```

The API listens on `http://localhost:8080`. Compose waits until `pg_isready -U billing -d billing` succeeds. That check is not an HTTP route, and the application has no health endpoint.

The API contract is [src/main/resources/openapi/billing-service.yaml](src/main/resources/openapi/billing-service.yaml). With no Spring profile, the running service serves that file at `http://localhost:8080/billing-service.yaml`. Swagger UI loads it at `http://localhost:8080/swagger-ui/index.html`. Controller scanning is disabled (`springdoc.paths-to-match: /__none__/**`), so the static file is the contract.

Both are on by default for local use. The `prod` profile sets `billing.openapi.enabled` and `springdoc.swagger-ui.enabled` to false, so those URLs are absent. The same switches are `BILLING_OPENAPI_ENABLED=false` and `SPRINGDOC_SWAGGER_UI_ENABLED=false`. This service does not authenticate callers. Leave the contract and Swagger UI disabled, or keep them off the public network, wherever the API is exposed.

```bash
java -jar billing-service.jar --spring.profiles.active=prod
```

Stop the containers and keep the `pgdata` volume:

```bash
docker compose down
```

Stop the containers and delete the database volume:

```bash
docker compose down -v
```

## API

| Method | Path | Result |
| --- | --- | --- |
| `POST` | `/transactions` | `201` and the stored transaction |
| `GET` | `/transactions/{id}` | `200` or `404` |
| `GET` | `/transactions` | `200` and a page |
| `PATCH` | `/transactions/{id}` | `200`, `400`, `404`, or `409` |
| `DELETE` | `/transactions/{id}` | `204`, `404`, or `409` |
| `POST` | `/invoices` | `201`, `400`, `404`, or `409` |
| `GET` | `/invoices/{id}` | `200` or `404` |
| `GET` | `/invoices` | `200` and a page |
| `PATCH` | `/invoices/{id}` | `200`, `400`, `404`, or `409`. Replaces the member list |
| `DELETE` | `/invoices/{id}` | `204` or `404` |

A successful delete has an empty body. A malformed UUID in the path is `400`.

Create a transaction with these fields. The flight example below is the success shape: `id`, `type`, `external_id`, `currency`, `occurred_at`, `total`, `tax_lines`, `fee_lines`, `metadata`, `created_at`, and `updated_at`.

- `type`: `flight`, `hotel`, `rail`, or `navan_fee`, at most 32 characters.
- `external_id`: required, at most 255 characters, unique.
- `currency`: exactly three ASCII letters. `usd` is stored and returned as `USD`.
- `occurred_at`: an instant.
- `total`: a money amount exact at two decimal places. `220`, `220.0`, and `220.00` are returned as `220.00`. `220.001` is `400` and is not rounded.
- `tax_lines`: required list, and it may be empty. Each line needs `name` (at most 255 characters) and `amount`. `rate` is optional and has at most six decimal places.
- `fee_lines`: required list, and it may be empty. Each line needs `name` (at most 255 characters) and `amount`.
- `metadata`: required, and it must match `type`. An unknown field for that type, an unknown type, an unknown `fee_kind`, or empty metadata is `400`.

Metadata by type:

- Flight: `origin`, `destination`, `fare`, and at least one coupon. A coupon needs `flight_number`, `from`, `to`, `departure`, and `arrival`. `carrier` is optional.
- Hotel: `name`, `address` (`street`, `city`, and `country`; `postal_code` is optional), `check_in`, `check_out`, `nights`, and `room_rate_per_night`. `extras` are optional, and each extra needs `name`.
- Rail: at least one leg. A leg needs `origin`, `destination`, `departure`, and `arrival`. `train_number` and `class` are optional.
- Navan fee: `fee_kind` of `trip_fee` or `agent_call_fee`. `description` and `related_external_id` are optional.

`PATCH /transactions/{id}` may send `currency`, `occurred_at`, `total`, `tax_lines`, `fee_lines`, and `metadata`. Omitted fields stay. A present `tax_lines` or `fee_lines` array replaces that collection, including `[]`. `type` or `external_id` in the body is `400` and writes nothing.

An invoice response is `id`, `currency`, `total`, `transactions`, `tax_rollups`, `fee_rollups`, `created_at`, and `updated_at`. Each snapshot has `transaction_id`, `position`, `type`, `total`, `tax_lines`, `fee_lines`, and `metadata`. The snapshot leaves out the live `external_id`, `occurred_at`, and per-transaction currency.

Error bodies include `existing_id` only for a duplicate external id:

- `400` `{ "error": "invalid_request" }`
- `404` `{ "error": "not_found" }`
- `409` `{ "error": "duplicate_external_id", "existing_id": "<uuid>" }`
- `409` `{ "error": "billed_transaction" }`
- `409` `{ "error": "mixed_currency" }`
- `409` `{ "error": "duplicate_transaction_id" }`
- `500` `{ "error": "internal_error" }`

`GET /transactions` and `GET /invoices` return `{ "items", "limit", "offset", "total" }`. Omitted `limit` is 50. Omitted `offset` is 0. `limit` outside 1–100, including `0` and `1000`, or a negative `offset`, is `400`. `items` are full resources. `total` is the count of all rows, not the page size. Transactions are ordered by `occurred_at DESC, id DESC`. Invoices are ordered by `created_at DESC, id DESC`.

## Business rules

- `external_id` is unique. A second `POST /transactions` with the same id returns `409` and `existing_id`. The stored row stays as it was, including when the second body has a different total or different coupons.
- One invoice accepts `transaction_id` or `transaction_ids`, and only one of those fields.
  - Both fields, neither field, or an empty list is `400` and writes no invoice.
  - A missing id is `404` and writes no invoice.
  - The same id repeated in one request is `409` with `duplicate_transaction_id` and is kept as a repeated id.
  - Mixed currencies are `409` with `mixed_currency` and write nothing.
- A transaction that is already on an invoice can be included on another invoice. The snapshot index on `transaction_id` allows more than one invoice.
- Create and patch copy `type`, `total`, metadata, tax lines, and fee lines into the invoice. Editing or deleting the live transaction afterward leaves that copy unchanged. A later change to the live total is invisible to `GET /invoices/{id}`.
- While any snapshot still references a transaction, `PATCH` and `DELETE` of that transaction return `409` with `billed_transaction` and write nothing. After every referencing invoice is deleted, or patched so it no longer includes that transaction, the transaction can be edited and deleted again.
- `PATCH /invoices/{id}` replaces the whole member list from the transactions as they are stored at that moment, in one write. A `404` or `409` during that replacement leaves the previous snapshots, currency, and total in place.
- `DELETE /invoices/{id}` returns `204` and removes that invoice's snapshots and copied lines. The source transactions remain.
- Invoice `total` is the sum of the copied transaction totals. Tax rollups group copied tax lines by name and rate. Fee rollups group copied fee lines by name. Hotel extras, including Breakfast, stay in metadata and stay out of fee lines and fee rollups.

## Transactions

Create a flight:

```bash
curl -s -X POST http://localhost:8080/transactions \
  -H 'Content-Type: application/json' \
  -d '{
    "type": "flight",
    "external_id": "flt-1001",
    "currency": "EUR",
    "occurred_at": "2026-03-01T08:30:00Z",
    "total": 220.00,
    "tax_lines": [{ "name": "Airport tax", "amount": 15.00 }],
    "fee_lines": [{ "name": "YQ", "amount": 25.00 }],
    "metadata": {
      "origin": "DUB",
      "destination": "LHR",
      "fare": 180.00,
      "coupons": [{
        "flight_number": "EI152",
        "carrier": "EI",
        "from": "DUB",
        "to": "LHR",
        "departure": "2026-03-15T07:40:00Z",
        "arrival": "2026-03-15T09:05:00Z"
      }]
    }
  }'
```

Use the returned `id` below.

```bash
curl -s http://localhost:8080/transactions/{id}
curl -s 'http://localhost:8080/transactions?limit=50&offset=0'
curl -s -X PATCH http://localhost:8080/transactions/{id} \
  -H 'Content-Type: application/json' \
  -d '{ "total": 230.00 }'
curl -s -X DELETE http://localhost:8080/transactions/{id}
```

## Invoices

```bash
curl -s -X POST http://localhost:8080/invoices \
  -H 'Content-Type: application/json' \
  -d '{ "transaction_ids": ["{id}"] }'
```

Use the returned invoice `id` below.

```bash
curl -s http://localhost:8080/invoices/{id}
curl -s 'http://localhost:8080/invoices?limit=50&offset=0'
curl -s -X PATCH http://localhost:8080/invoices/{id} \
  -H 'Content-Type: application/json' \
  -d '{ "transaction_ids": ["{id}"] }'
curl -s -X DELETE http://localhost:8080/invoices/{id}
```

See [ARCHITECTURE.md](ARCHITECTURE.md) for the schema, lock order, and SQL.

## Logging

Each request gets an id. A caller may send `X-Request-Id` using 1–64 characters from `A-Z`, `a-z`, `0-9`, `.`, `_`, and `-`. Any other value is replaced with a generated UUID. The id used is returned in `X-Request-Id` and included in the console log pattern.

Successful requests are logged at DEBUG. Expected client errors, including a duplicate `409`, are logged at WARN with the stable error code and without a stack trace. An unexpected `500` is logged once at ERROR with the request id and the stack trace. The response body uses `internal_error` and does not include the exception message.

An access line can include the request id, operation, resource id, status, duration, and error code. It does not include the request or response body, transaction metadata, addresses, hotel details, the raw `external_id`, the query string, or SQL bind parameters. A resource id is the transaction or invoice UUID from the path.

Application logs go to the console. There is no log file path. Read them with `docker compose logs api`. Database logs are `docker compose logs postgres`. Successful calls appear in the API logs only when debug logging is enabled.

These logs are for operating the service. They are not a financial audit trail. Transaction and invoice ids are not metric labels.

## Development

Flyway is enabled and runs on startup. Migrations live in [src/main/resources/db/migration](src/main/resources/db/migration). The current files are `V1__create_schema.sql` and `V2__currency_check.sql`. A new change is the next version, `V3__<description>.sql`. Hibernate `ddl-auto` is `validate`, so the application does not create or alter tables.

To run without Docker, start PostgreSQL 16 on `localhost:5432` with database `billing` and the local user and password from `application.yml`, then start the API:

```bash
./mvnw spring-boot:run
```

The API listens on port `8080`.

## Tests

```bash
./mvnw test
```

Tests start their own PostgreSQL 16 with Testcontainers. A database on the host is not required. JaCoCo fails the build when line coverage of `com.navan.billingservice` is below 80%. The build has no formatter or linter command.

HTTP contract checks and the invoice flow run against a started API:

```bash
npx --yes newman run postman/billing-service.postman_collection.json \
  -e postman/local.postman_environment.json
```

Each run uses a new external id, then deletes the invoices and transactions it created. Concurrent duplicate posts, rollback, and database guarantees stay in the PostgreSQL integration tests.
