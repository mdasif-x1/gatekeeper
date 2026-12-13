# 04 — Analytics Service (`analytics-service`)

## 1. Kafka Consumer (`AccessEventConsumer`)

- **Topic**: `${gateway.kafka.access-topic:gateway-access-events}`
- **Group**: `${gateway.kafka.access-group:analytics-access-consumer}`
- **Deserialization**: Uses Jackson `ObjectMapper` to deserialize JSON into `AccessEventDocument`.
- **Validation**: Discards malformed JSON (`JacksonException`) or events with missing/blank `eventId` (logs warning and returns without throwing, preventing infinite consumer retries).
- **Duplicate Handling**: Persists via `accessEventRepository.save(document)` and catches `DuplicateKeyException` on the unique `eventId` index, logging at debug level.

## 2. Access Event Model (`AccessEventDocument`)

Mapped to MongoDB collection `access_events`:
- `eventId` (unique index)
- `correlationId`
- `organizationId` (indexed, nullable for unmatched routes)
- `routeId` (nullable for unmatched routes)
- `method`
- `path`
- `statusCode`
- `durationMs`
- `rateLimited`
- `idempotentReplay`
- `occurredAt` (indexed `Instant`)

## 3. Analytics API (`AnalyticsController` & `AnalyticsService`)

- **Endpoint**: `GET /api/analytics/summary?organizationId=...&from=...&to=...`
- **Security (`Security.java`)**: OAuth2 Resource Server with HS256 JWT decoder using the same `${security.jwt.secret}` as Management. Maps `role` claim to `ROLE_<role>`.
- **Tenant Isolation (`AnalyticsService.resolveOrganizationId`)**:
  - `TENANT_ADMIN`: Always scoped to JWT `organizationId` claim. If `requestedOrgId` is provided and differs from JWT `organizationId`, throws `403 Forbidden`.
  - `PLATFORM_ADMIN`: Can query a specific `organizationId` or all organizations (`organizationId == null`).
- **Aggregations (`MongoTemplate`)**:
  - Status distribution (`statusCode` group count → `totalRequests`, `successfulRequests` `< 400`, `errorRequests` `>= 400`).
  - Route breakdown (`routeId` group count, `null` mapped to `"unmatched"`).
  - Rate-limited count, idempotent replay count, and average duration (`averageDurationMs`).
