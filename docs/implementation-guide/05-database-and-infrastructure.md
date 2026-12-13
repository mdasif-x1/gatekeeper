# 05 — Database and Infrastructure

## 1. MySQL & Flyway (`api-management-service`)

Migrations in `api-management-service/src/main/resources/db/migration`:
- **`V1__create_api_management_schema.sql`**:
  - `roles` (`id`, `name` unique)
  - `organizations` (`id`, `name` unique, `slug` unique, `status`, `deleted_at`, `created_at`, `updated_at`)
  - `management_users` (`id`, `username` unique, `email`, `password_hash`, `enabled`, `role_id` FK, `organization_id` FK with `uk_management_users_organization`)
  - `api_routes` (`id`, `organization_id` FK, `route_id`, `name`, `path_pattern`, `target_base_url`, `target_path_prefix`, `allowed_methods`, `requests_per_minute`, `response_timeout_ms`, `idempotency_enabled`, `active`, `version`, `created_at`, `updated_at`)
  - `route_header_rules` (`id`, `api_route_id` FK cascade delete, `direction`, `action`, `header_name`, `header_value`)
  - `route_configuration_versions` (`id`, `organization_id`, `route_id`, `version_number`, `change_type`, `configuration_snapshot`, `changed_by`, `created_at`)
  - `control_plane_audit_records` (`id`, `organization_id`, `actor_username`, `action`, `resource_type`, `resource_id`, `details`, `created_at`)
- **`V2__seed_management_roles.sql`**: Seeds `PLATFORM_ADMIN`, `TENANT_ADMIN`, `GATEWAY_SERVICE`.
- **`V3__seed_platform_accounts.sql`**: Seeds `platform-admin` and `gateway-service` accounts.

## 2. Redis (`smart-gateway-service`)

- **Rate Limiting**: `gateway:rate:<organizationId>:<routeId>:<clientIp>` (60s TTL, atomic Lua `INCR` + `EXPIRE`).
- **Idempotency**: `gateway:idempotency:<organizationId>:<routeId>:<sha256(key)>` (JSON `IdempotencyRecord`, `SET NX EX` + Lua `completeScript`/`releaseScript`).

## 3. Apache Kafka

| Topic | Producer | Consumer | Purpose |
|---|---|---|---|
| `gateway-configuration-events` | `GatewayConfigurationKafkaPublisher` | `ConfigurationEventConsumer` | Notify Gateway to refresh routes after Management commit |
| `gateway-access-events` | `AccessEventPublisher` | `AccessEventConsumer` | Stream request access events to Analytics |

## 4. MongoDB (`analytics-service`)

- **Collection**: `access_events`
- **Unique Index**: `eventId` (prevents duplicate event persistence on Kafka redelivery).
- **Query Indexes**: `organizationId`, `occurredAt`.

## 5. Docker Compose (`compose.yaml`)

- `redis`: `redis:8-alpine` on port `6379`
- `kafka`: `apache/kafka:4.4.0` (KRaft mode) on port `9092`
- `mongodb`: `mongo:8` on port `27017` with `mongodb_data` volume
