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
