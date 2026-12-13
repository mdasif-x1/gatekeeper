# GateKeeper — Complete Implementation & Interview Guide

Welcome to the **GateKeeper** implementation guide. GateKeeper is a multi-tenant API Gateway and API Management platform built with **Java 21**, **Spring Boot 4.1.1**, **MySQL + Flyway**, **Redis**, **Apache Kafka**, and **MongoDB**.

## Services

| Service | Responsibility | Local Port |
|---|---|---:|
| `api-management-service` | Control plane: auth, organizations, tenant admins, routes, versioning, auditing | `8085` |
| `smart-gateway-service` | Data plane: dynamic routing, rate limiting, POST idempotency, reverse proxy, access events | `8080` (local override `8083`) |
| `analytics-service` | Analytics plane: Kafka access-event consumer, MongoDB persistence, tenant-isolated reporting | `8082` |

## Documentation Index

1. [01-architecture.md](./01-architecture.md) — Three-service architecture, control/data/analytics planes, and technology choices.
2. [02-api-management-service.md](./02-api-management-service.md) — Authentication, JWT, RBAC, organizations, tenant admins, routes, versioning, auditing.
3. [03-smart-gateway-service.md](./03-smart-gateway-service.md) — Request pipeline, `RouteRegistry`, Kafka refresh, Redis rate limiting & idempotency, `RestClient` proxy.
4. [04-analytics-service.md](./04-analytics-service.md) — `AccessEventConsumer`, `AccessEventDocument`, MongoDB indexes, `AnalyticsService` aggregations.
5. [05-database-and-infrastructure.md](./05-database-and-infrastructure.md) — MySQL Flyway schema (`V1`–`V3`), Redis keys, Kafka topics, MongoDB, Docker Compose.
6. [06-api-reference.md](./06-api-reference.md) — Complete endpoint reference with roles, DTOs, and status codes.
7. [07-end-to-end-flows.md](./07-end-to-end-flows.md) — 10 Mermaid sequence/flow diagrams covering every major workflow.
8. [08-testing-and-verification.md](./08-testing-and-verification.md) — Automated test suites (59/59) and live E2E verification evidence.
9. [09-interview-questions.md](./09-interview-questions.md) — Level 1–4 interview Q&A (English + Hinglish) with exact class/method references.
10. [10-known-limitations.md](./10-known-limitations.md) — Documented architectural and implementation limitations.
