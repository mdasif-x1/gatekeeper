# 01 — System Architecture

## 1. Three-Service Design

GateKeeper separates responsibilities into three independent Spring Boot 4.1.1 applications:

1. **Control Plane (`api-management-service`, port `8085`)**
   - Manages organizations, `TENANT_ADMIN` accounts, route definitions, header rules, route version snapshots, and control-plane audit records.
   - Issues HS256 JWTs for `PLATFORM_ADMIN`, `TENANT_ADMIN`, and `GATEWAY_SERVICE`.
   - Publishes configuration-change events to Kafka (`gateway-configuration-events`) after database transaction commit.

2. **Data Plane (`smart-gateway-service`, configured `server.port=8080`, local runtime override `8083`)**
   - Loads active routes from Management on startup (`GatewayConfigurationLoader`) and refreshes them on Kafka notifications (`ConfigurationEventConsumer`).
   - Processes incoming client traffic through correlation ID assignment, `PathPatternParser` route matching, HTTP method enforcement, Redis fixed-window rate limiting, Redis POST idempotency, header transformation, path rewriting, and `RestClient` reverse proxying.
   - Publishes asynchronous `GatewayAccessEvent` records to Kafka (`gateway-access-events`).

3. **Analytics Plane (`analytics-service`, port `8082`)**
   - Consumes `gateway-access-events` via `AccessEventConsumer` and persists `AccessEventDocument` records into MongoDB (`access_events`).
   - Exposes `GET /api/analytics/summary` secured by the same HS256 JWT contract and strict tenant isolation.

## 2. Architecture Diagram

```mermaid
flowchart LR
    Client["Client / Browser"] -->|UI & Control APIs| Mgmt["api-management-service (8085)"]
    Client -->|API Traffic| Gw["smart-gateway-service (8083)"]
    Client -->|Reporting API| Analytics["analytics-service (8082)"]

    Mgmt -->|JPA / Flyway| MySQL[("MySQL 3306")]
    Mgmt -->|AFTER_COMMIT| Kafka["Apache Kafka 9092"]
    Kafka -->|gateway-configuration-events| Gw
    Gw -->|GET /api/gateway/routes| Mgmt
    Gw -->|Rate Limit & Idempotency| Redis[("Redis 6379")]
    Gw -->|HTTP RestClient| Backend["Upstream Backend"]
    Gw -->|gateway-access-events| Kafka
    Kafka -->|access_events| Analytics
    Analytics -->|MongoTemplate| Mongo[("MongoDB 27017")]
```

## 3. Technology Stack & Rationale

- **Java 21 & Spring Boot 4.1.1**: Modern LTS runtime with Spring Security OAuth2 Resource Server, Spring Data JPA, Spring Data Redis, Spring Data MongoDB, and Spring Kafka.
- **MySQL + Flyway**: Relational integrity for organizations, users, routes, header rules, version snapshots, and audit records.
- **Redis**: Low-latency atomic Lua scripts for fixed-window rate limiting and POST idempotency.
- **Apache Kafka**: Decouples control-plane configuration updates from Gateway and data-plane access events from Analytics.
- **MongoDB**: Flexible document storage and aggregation pipelines for high-volume access-event analytics.
