# 03 — Smart Gateway Service (`smart-gateway-service`)

## 1. Request-Processing Pipeline (`GatewayService.handle`)

Incoming requests hit `GatewayController` (`/**` excluding `/health`) and are processed by `GatewayService.handle(...)` in this exact order:

1. **Correlation ID**: Reads `X-Correlation-ID` header or generates a UUID.
2. **Route Matching**: `RouteRegistry.find(requestPath)` matches against compiled `PathPattern`s sorted by `PathPattern.SPECIFICITY_COMPARATOR`.
3. **Route Not Found**: If no match, throws `GatewayPolicyException(404, ..., "ROUTE_NOT_FOUND")`.
4. **Allowed Method Check**: If HTTP method is not in `route.getAllowedMethods()`, throws `GatewayPolicyException(405, ..., "METHOD_NOT_ALLOWED")` with `Allow` header.
5. **Rate Limiting**: `RateLimitService.check(route, clientIp)` executes a Redis Lua fixed-window script. If exceeded, throws `429` (`RATE_LIMIT_EXCEEDED`). If Redis fails, throws `503` (`POLICY_UNAVAILABLE`).
6. **POST Idempotency**: If `POST` and `route.isIdempotencyEnabled()`, `IdempotencyService` validates `Idempotency-Key` (`400` if missing), hashes the body with SHA-256, acquires a Redis `SET NX EX` lock (`409` if in-flight), or replays cached response (`422` if body hash differs).
7. **Request Header Transformation**: Applies `REQUEST` `ADD`/`REMOVE` rules while protecting `X-Correlation-ID` and filtering hop-by-hop headers.
8. **Path Rewriting**: Strips matched `sourcePrefix` and prepends `route.getTargetPathPrefix()` onto `route.getTargetBaseUrl()`, preserving query parameters.
9. **Backend Forwarding**: Uses cached `RestClient` with per-route connect/read timeouts (`responseTimeoutMs`).
   - Timeout → `504 Gateway Timeout`
   - Connection failure → `502 Bad Gateway`
   - Backend 4xx/5xx → Preserved and returned to client
10. **Response Header Transformation**: Applies `RESPONSE` `ADD`/`REMOVE` rules while protecting `X-Correlation-ID` and `X-RateLimit-*` headers.
11. **Access Event Publishing**: `AccessEventPublisher.publish(...)` asynchronously sends `GatewayAccessEvent` to Kafka (`gateway-access-events`) in a `finally`/after-completion path without altering the client response.

## 2. Route Registry & Kafka Refresh

- `GatewayConfigurationLoader` implements `ApplicationRunner` to call `ManagementApiClient.fetchActiveRoutes()` on startup.
- `ManagementApiClient` authenticates with `gateway-service` credentials, caches the JWT, and refreshes on `401`.
- `ConfigurationEventConsumer` listens on `${gateway.kafka.configuration-topic}` (`gateway-configuration-events`) and calls `configurationLoader.refresh()`.
- `RouteRegistry.replaceAll(...)` compiles all `PathPattern`s, sorts by specificity, and atomically swaps an `AtomicReference<List<CompiledRoute>>` with an unmodifiable list.

## 3. Redis Rate Limiting (`RateLimitService`)

- **Algorithm**: Fixed-window counter (60-second window) via atomic Lua script (`INCR` + `EXPIRE` on first hit + `TTL`).
- **Key Format**: `gateway:rate:<organizationId>:<routeId>:<clientIp>` (colons in IP replaced with `_`).
- **Failure Mode**: Fail-closed (`503 Service Unavailable`).

## 4. Redis Idempotency (`IdempotencyService`)

- **Scope**: `POST` requests on routes with `idempotencyEnabled=true`.
- **Key Format**: `gateway:idempotency:<organizationId>:<routeId>:<sha256(idempotencyKey)>`.
- **States**: `PROCESSING` (with owner token) → `COMPLETED` (with status, headers, body, bodyHash) via Lua scripts (`completeScript` / `releaseScript`).
- **Concurrency**: Duplicate in-flight requests receive `409 Conflict`.
