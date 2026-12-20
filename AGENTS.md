# Billing service

Java package stays `com.navan.billingservice`. New code goes in the folder that matches its role.

```
src/main/java/com/navan/billingservice/
├── BillingServiceApplication.java
├── controller/
├── service/
├── model/
├── repository/
├── dto/
└── exception/
src/main/resources/
├── application.yml
└── db/migration/
    └── V1__create_schema.sql
```

- `controller` handles HTTP and maps errors to status codes.
- `service` holds business rules.
- `model` holds JPA entities.
- `repository` holds Spring Data repositories.
- `dto` holds request and response records.
- `exception` holds API exceptions.

Do not add authentication, a UI, Redis, or Kafka.

## Code quality

- Use Java 21 and the existing Spring Boot conventions in this repository.
- Keep controllers focused on HTTP handling. Put business rules in services and database access in repositories.
- Keep classes and methods small and focused. Avoid god classes, duplicated logic, and unnecessary abstractions.
- Use clear, descriptive names. Prefer explicit code over clever or overly compressed code.
- Use request and response DTOs at the API boundary. Do not expose JPA entities directly from controllers.
- Validate requests at the API boundary and return consistent error responses with appropriate HTTP status codes.
- Use `BigDecimal` for money. Never use `float` or `double` for monetary calculations.
- Put transaction boundaries around multi-row writes. Transaction headers, tax lines, and fee lines must save or roll back together.
- Enforce identity and integrity rules in PostgreSQL constraints as well as in application logic.
- Keep invoice snapshots independent from live transactions. Do not build invoice responses by joining to mutable transaction data.
- Use Flyway migrations for schema changes. Do not rely on Hibernate auto-DDL.
- Use database pagination and indexes for list endpoints. Do not load an entire table to paginate in application memory.
- Avoid N+1 queries when loading transaction or invoice lists. Fetch related data deliberately and verify the query shape.
- Preserve all supported request fields through persistence and GET responses, including nested metadata and line items.
- Do not add dependencies, infrastructure, or abstractions without a clear need for this MVP.
- Do not commit secrets, local database files, build output, or generated files.
- Before finishing, run the project test command and report the result. Do not claim tests passed unless they were run.

## Tests

- Run tests with `./mvnw test`. JaCoCo must keep line coverage of `com.navan.billingservice` at or above 80%. Do not lower the check or exclude production code to pass it.
- Put unit tests under `src/test/java/com/navan/billingservice/`, named for the class they cover. Unit tests call the class directly. Use mocks only for repositories. Do not start PostgreSQL, Spring, or Testcontainers for money, currency, paging, metadata, patch parsing, exception mapping, or service rules.
- Keep API behavior in the existing Testcontainers tests: `TransactionBehaviorTests` and `InvoiceBehaviorTests`, sharing `TransactionApiTest` and `PostgresTestConfiguration`. Cover persistence, HTTP status codes, and concurrency there. Do not mock SQL.
- Add or update tests for behavior changes, especially validation, duplicate handling, concurrency, invoice snapshots, and update/delete rules.
- Keep tests deterministic. Use the JSON fixtures under `src/test/resources/fixtures` for the required transaction and invoice scenarios. Compare money with `BigDecimal`, not `double`.
- Do not claim tests passed unless `./mvnw test` was run.

## Layer responsibilities

### Controller layer

- Controllers define HTTP routes and status codes.
- Accept request DTOs and return response DTOs; do not expose JPA entities.
- Delegate business operations to services.
- Do not put database queries, transaction boundaries, or business rules in controllers.
- Keep controllers thin: handle HTTP input/output and any necessary request-to-service mapping.

### Service layer

- Services implement business rules and coordinate repositories.
- Put transaction boundaries on service operations that perform multiple related database writes.
- Enforce duplicate, billed-transaction, currency, and invoice snapshot rules here, backed by database constraints where appropriate.
- Do not return persistence entities directly from service methods used by controllers; map to response DTOs at a clear boundary.
- Do not take an `EntityManager` or flush or clear the persistence context. Ask a repository for a fresh read after writes in the same transaction.
- Keep each service focused on one domain responsibility.

### Repository layer

- Repositories handle database access only.
- Use explicit, bounded queries for list endpoints; never load all rows to paginate in memory.
- Add or use indexes that support lookup, membership checks, and pagination queries.
- Do not put business decisions or HTTP status handling in repositories.
- Fetch related data deliberately to avoid N+1 queries.
- Use database constraints for invariants such as `external_id` uniqueness and snapshot relationships.
- After writes in the same transaction, refresh the persistence context in the repository so a later read sees those rows.


