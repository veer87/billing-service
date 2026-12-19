# Billing service

HTTP API for Navan travel transactions and invoices. Transactions are stored in PostgreSQL. An invoice copies those rows into snapshots, so a later edit does not change a billed invoice.

Java 21, Spring Boot, Flyway, and PostgreSQL 16.

## Run

Start the API and the database:

```bash
docker compose up --build
```

The API listens on `http://localhost:8080`.

Stop the containers:

```bash
docker compose down
```

Stop the containers and delete the database volume:

```bash
docker compose down -v
```

## Tests

```bash
./mvnw test
```

Tests start their own PostgreSQL with Testcontainers. A database on the host is not required.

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

`GET /transactions` defaults to 50 items. `limit` must be from 1 to 100.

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

See [ARCHITECTURE.md](ARCHITECTURE.md) for the schema, snapshot rules, and duplicate handling.
