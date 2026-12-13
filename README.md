# GateKeeper

A multi-tenant **API Management & Smart API Gateway** platform built with **Java 21** and **Spring Boot 4.1.1**.

## Problem Statement & Purpose
GateKeeper separates control-plane administration, data-plane request routing/enforcement, and asynchronous usage analytics into three independently deployable Spring Boot services, demonstrating multi-tenant isolation, distributed rate limiting, POST idempotency, and event-driven configuration synchronization.

## Architecture

```mermaid
flowchart LR
    Client["Client / Browser"] -->|Control APIs & UI| Mgmt["api-management-service (8085)"]
    Client -->|API Traffic| Gw["smart-gateway-service (8080)"]
    Client -->|Reporting API| Analytics["analytics-service (8082)"]

    Mgmt -->|JPA / Flyway| MySQL[("MySQL 8")]
    Mgmt -->|AFTER_COMMIT| Kafka["Apache Kafka"]
    Kafka -->|gateway-configuration-events| Gw
    Gw -->|GET /api/gateway/routes| Mgmt
    Gw -->|Rate Limit & Idempotency| Redis[("Redis 8")]
    Gw -->|HTTP RestClient / HttpClient 5| Backend["Upstream Backend"]
    Gw -->|gateway-access-events| Kafka
    Kafka -->|access_events| Analytics
    Analytics -->|MongoTemplate| Mongo[("MongoDB 8")]
```

| Service | Responsibility | Default Port |
|---|---|---:|
| `api-management-service` | Organizations, users, JWT auth, RBAC, route CRUD, versioning, auditing | `8085` |
| `smart-gateway-service` | Dynamic routing, reverse proxy, SSRF protection, Redis rate limit & idempotency | `8080` |
| `analytics-service` | Kafka access-event consumer, MongoDB persistence, tenant-isolated reporting | `8082` |

## Key Features
- **Control Plane (`api-management-service`)**: `PLATFORM_ADMIN`, `TENANT_ADMIN`, and `GATEWAY_SERVICE` RBAC with HS256 JWTs, organization lifecycle + soft delete, route CRUD with `/{orgSlug}/` prefix enforcement, route version snapshots, audit history, and `@TransactionalEventListener(AFTER_COMMIT)` Kafka notifications.
- **Data Plane (`smart-gateway-service`)**: `PathPatternParser` specificity matching, `ReentrantLock`-serialized `RouteRegistry` refresh, `@Scheduled` reconciliation, Apache HttpClient 5 reverse proxy with custom `SsrfDnsResolver` and disabled redirects, Redis Lua fixed-window rate limiting (`429`/`503`), Redis POST idempotency (`SET NX EX` + SHA-256 fingerprinting), `X-Correlation-ID` propagation, and async Kafka access events.
- **Analytics Plane (`analytics-service`)**: Idempotent Kafka consumer (`eventId` unique index), MongoDB aggregations (`MongoTemplate`), and strict `TENANT_ADMIN` isolation (`403` on cross-tenant queries).
- **Operational Readiness**: `/health` (liveness) and `/health/readiness` (DB/routes/MongoDB probes) plus `server.shutdown=graceful` (`30s`) across all three services.

## Technology Stack
- **Language & Framework**: Java 21, Spring Boot 4.1.1, Maven (Maven Wrapper)
- **Security**: Spring Security, OAuth2 Resource Server (HS256 JWT), BCrypt
- **Databases & Messaging**: MySQL 8 + Flyway, Redis 8, Apache Kafka 4.4.0, MongoDB 8
- **HTTP Client**: Spring `RestClient` + Apache HttpClient 5

## Repository Structure
```text
gatekeeper/
├── api-management-service/   # Control plane (MySQL, Flyway, Kafka producer)
├── smart-gateway-service/    # Data plane (Redis, Kafka consumer/producer, HttpClient 5)
├── analytics-service/        # Analytics plane (Kafka consumer, MongoDB)
├── docs/implementation-guide/ # Architecture, API reference, flows, and limitations
├── compose.yaml              # Local Redis, Kafka, and MongoDB
└── .github/workflows/ci.yml  # CI build & test workflow
```

## Prerequisites
- **Java 21+**
- **Docker & Docker Compose** (for Redis, Kafka, MongoDB)
- **MySQL 8** running locally on `localhost:3306` with database `gatekeeper_management`

## Local Setup & Running

### 1. Start Infrastructure
```bash
docker compose up -d redis kafka mongodb
```

### 2. Start Services (in separate terminals)
```bash
# Terminal 1 — API Management Service (8085)
cd api-management-service
./mvnw spring-boot:run

# Terminal 2 — Smart Gateway Service (8080, or --server.port=8083 if 8080 is occupied)
cd smart-gateway-service
./mvnw spring-boot:run

# Terminal 3 — Analytics Service (8082)
cd analytics-service
./mvnw spring-boot:run
```
*(On Windows PowerShell, use `.\mvnw.cmd` instead of `./mvnw`.)*

### 3. Production Environment Variables (`--spring.profiles.active=prod`)
- **Management**: `GATEKEEPER_DB_URL`, `GATEKEEPER_DB_USERNAME`, `GATEKEEPER_DB_PASSWORD`, `GATEKEEPER_JWT_SECRET` (`>= 32` UTF-8 bytes), `GATEKEEPER_KAFKA_SERVERS`
- **Gateway**: `GATEKEEPER_GATEWAY_USERNAME`, `GATEKEEPER_GATEWAY_PASSWORD`, `GATEKEEPER_MANAGEMENT_URL`, `GATEKEEPER_KAFKA_SERVERS`, `GATEKEEPER_REDIS_HOST`, `GATEKEEPER_REDIS_PORT` (optional, default `6379`)
- **Analytics**: `GATEKEEPER_MONGO_URI`, `GATEKEEPER_KAFKA_SERVERS`, `GATEKEEPER_JWT_SECRET` (must match Management)

## Running Tests
Each service is an independent Maven project:
```bash
cd api-management-service && ./mvnw test
cd smart-gateway-service && ./mvnw test
cd analytics-service && ./mvnw test
```

## Documentation
- [Implementation Guide Overview](docs/implementation-guide/README.md)
- [System Architecture](docs/implementation-guide/01-architecture.md)
- [API Reference](docs/implementation-guide/06-api-reference.md)
- [End-to-End Flows](docs/implementation-guide/07-end-to-end-flows.md)
- [Testing & Verification](docs/implementation-guide/08-testing-and-verification.md)
- [Known Limitations](docs/implementation-guide/10-known-limitations.md)

## Security & Deployment Status
- **Security**: Production profile enforces `gatekeeper.security.ssrf.allow-private=false` and `>= 32`-byte JWT secrets. Rotate seeded `V3` Flyway credentials before external deployment.
- **Deployment Status**: Local engineering and E2E verification are complete; external cloud/Render deployment verification is **pending**.
