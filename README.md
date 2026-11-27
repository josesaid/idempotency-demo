# Idempotency Demo (Spring Boot)

![Java](https://img.shields.io/badge/Java-21-ED8B00?logo=openjdk&logoColor=white) ![Spring Boot](https://img.shields.io/badge/Spring_Boot-3.3.5-6DB33F?logo=springboot&logoColor=white) ![H2](https://img.shields.io/badge/H2-in--memory-1F6FEB?logoColor=white) ![Spring Data JPA](https://img.shields.io/badge/Spring_Data_JPA-Hibernate-59666C?logo=hibernate&logoColor=white)

A payments endpoint that charges **at most once** per `Idempotency-Key`, even with client retries, a reused key with a different body, or several concurrent requests with the same key.

Project page: https://josesaid.github.io/idempotency-demo/

Article on dev.to: [Charge Once, Retry Forever: Idempotency Keys in Spring Boot](https://dev.to/said_olano/charge-once-retry-forever-idempotency-keys-in-spring-boot-p01)

## Overview

`POST /payments` requires an `Idempotency-Key` header. The first request with a key reserves it in the `idempotency_record` table (status `PROCESSING`), calls the simulated payment provider, and stores the response (status `COMPLETED`). Later requests with the same key never reach the provider:

| Situation | Answer |
|---|---|
| New key | `201 Created`, one real charge |
| Same key, same body, already completed | `200 OK` with the stored response |
| Same key, same body, still processing | `409 Conflict` |
| Same key, different body | `422 Unprocessable Entity` |
| Provider throws | Reservation released, error returned, the key can be retried |

The database `UNIQUE` constraint on the key is what decides races between concurrent requests, not the initial lookup.

**Relation to Kafka:** this demo does not use Kafka, but the same pattern applies to Kafka consumers. Kafka delivers at least once, so a consumer can receive the same event twice. Using the event ID as the idempotency key, with a `UNIQUE` table that records processed IDs, makes the consumer apply each event only once. See [outbox-demo](https://github.com/josesaid/outbox-demo) for the producer side.

## Stack

| Item | Value |
|---|---|
| Language | Java 21 |
| Framework | Spring Boot 3.3.5 (Web, Data JPA) |
| Database | H2 in memory (`jdbc:h2:mem:paymentsdb`) |
| Messaging | Not used |
| Cloud | Not used |
| Docker | Not used |
| Build | Maven 3.9+ |
| Port | 8080 |

## Architecture

```
Client ──► PaymentController ──► PaymentFacade ──┬──► IdempotencyRepository ─► H2 (findByKey)
                                                 ├──► IdempotencyReserver   ─► H2 (own transaction each)
                                                 └──► PaymentService (simulated provider, 2 s)
```

### Components and classes

```
src/main/java/com/mx/development/jose/said/
├── IdempotencyDemoApplication.java
├── idempotency/
│   ├── IdempotencyRecord.java      entity with a UNIQUE key, request hash, status and stored response
│   ├── IdempotencyRepository.java  findByKey
│   └── IdempotencyReserver.java    reserve / complete / release, each in REQUIRES_NEW
└── payment/
    ├── PaymentController.java      POST /payments, GET /payments/executions
    ├── PaymentFacade.java          idempotency logic (hash, lookup, reserve, replay)
    ├── PaymentService.java         simulates the provider and counts real charges
    ├── PaymentRequest.java
    └── PaymentResponse.java
```

- **PaymentFacade** computes `SHA-256` of the JSON body, looks the key up, and either reserves it and charges, or answers from the existing record (hash first, then status).
- **IdempotencyReserver** is a separate bean so that `@Transactional(propagation = REQUIRES_NEW)` applies: the `PROCESSING` row is committed before the provider is called, so other requests can see it.
- **PaymentService** sleeps `app.payment.delay-ms` to make concurrency visible and counts executions.

## Persistence

Table `idempotency_record` (created by Hibernate, `ddl-auto=create-drop`):

| Column | Notes |
|---|---|
| `id` | identity |
| `idem_key` | `UNIQUE`, up to 100 chars |
| `request_hash` | SHA-256 of the request body |
| `status` | `PROCESSING` or `COMPLETED` |
| `response_body` | stored JSON response |
| `created_at` | timestamp |

The H2 console is at `http://localhost:8080/h2-console` (JDBC URL `jdbc:h2:mem:paymentsdb`, user `sa`).

## Configuration

| Variable / property | Where it is used | Default |
|---|---|---|
| `SPRING_DATASOURCE_PASSWORD` | `spring.datasource.password` in `application.properties` | empty (in-memory H2) |
| `app.payment.delay-ms` | `PaymentService`, simulated provider latency | `2000` |

## Endpoints

| Method | Path | Description |
|---|---|---|
| `POST` | `/payments` | Creates a payment. Header `Idempotency-Key` is required. Body: `accountFrom`, `accountTo`, `amount`, `currency` |
| `GET` | `/payments/executions` | Number of real charges executed (demo helper) |

## Run

```bash
mvn spring-boot:run
```

### Try it with curl

```bash
# 1. First request: 201 Created
curl -i -X POST http://localhost:8080/payments \
  -H "Content-Type: application/json" -H "Idempotency-Key: pago-001" \
  -d '{"accountFrom":"ACC-1","accountTo":"ACC-2","amount":150.00,"currency":"MXN"}'

# 2. Retry with the same key: 200 OK, same paymentId, no new charge (repeat the command above)

# 3. Same key, different amount: 422
curl -i -X POST http://localhost:8080/payments \
  -H "Content-Type: application/json" -H "Idempotency-Key: pago-001" \
  -d '{"accountFrom":"ACC-1","accountTo":"ACC-2","amount":999.00,"currency":"MXN"}'

# 4. Concurrent requests with a new key: one 201, the others 409 while the charge runs
for i in 1 2 3; do
  curl -s -o /dev/null -w "%{http_code}\n" -X POST http://localhost:8080/payments \
    -H "Content-Type: application/json" -H "Idempotency-Key: pago-002" \
    -d '{"accountFrom":"ACC-1","accountTo":"ACC-2","amount":50.00,"currency":"MXN"}' &
done; wait

# 5. Real charges so far: 2 (pago-001 and pago-002)
curl http://localhost:8080/payments/executions
```

## Tests

```bash
mvn test
```

`IdempotencyTest` (Spring Boot test on a random port, 300 ms provider latency) covers:

- a retry with the same key returns the same `paymentId` and charges once;
- the same key with another body returns `422`;
- 8 concurrent requests with the same key produce exactly one charge and one `201`.

## Diagrams

An overview page (the path of one request, the decision flow, the row states and the five scenarios) plus one sequence diagram per scenario, in English and Spanish:

- [Idempotency workflow (English)](https://josesaid.github.io/idempotency-demo/diagrams/english/workflow-english.html)
- [Flujo de idempotencia (español)](https://josesaid.github.io/idempotency-demo/diagrams/spanish/flujo-espa%C3%B1ol.html)

| Scenario | English | Español |
|---|---|---|
| A · First request (201) | [Sequence diagram](https://josesaid.github.io/idempotency-demo/diagrams/english/scenario-a-first-request.html) | [Diagrama de secuencia](https://josesaid.github.io/idempotency-demo/diagrams/spanish/escenario-a-primera-peticion.html) |
| B · Retry with the same key (200) | [Sequence diagram](https://josesaid.github.io/idempotency-demo/diagrams/english/scenario-b-retry-same-key.html) | [Diagrama de secuencia](https://josesaid.github.io/idempotency-demo/diagrams/spanish/escenario-b-reintento-misma-clave.html) |
| C · Same key, different body (422) | [Sequence diagram](https://josesaid.github.io/idempotency-demo/diagrams/english/scenario-c-different-body.html) | [Diagrama de secuencia](https://josesaid.github.io/idempotency-demo/diagrams/spanish/escenario-c-cuerpo-distinto.html) |
| D · Concurrent requests (201 + 409) | [Sequence diagram](https://josesaid.github.io/idempotency-demo/diagrams/english/scenario-d-concurrent-requests.html) | [Diagrama de secuencia](https://josesaid.github.io/idempotency-demo/diagrams/spanish/escenario-d-peticiones-concurrentes.html) |
| E · Provider failure (500 → 201) | [Sequence diagram](https://josesaid.github.io/idempotency-demo/diagrams/english/scenario-e-provider-failure.html) | [Diagrama de secuencia](https://josesaid.github.io/idempotency-demo/diagrams/spanish/escenario-e-falla-del-proveedor.html) |

## Known limitations

- The provider is simulated and never fails, so the release path (scenario E) is not exercised by the tests.
- `release()` assumes the provider surely did not charge. After an ambiguous timeout, a real system should ask the provider before releasing the key.
- Records never expire; a real system would add a TTL or a cleanup job.
- H2 in memory: all data is lost on restart.
- Code comments and test names are in Spanish.
