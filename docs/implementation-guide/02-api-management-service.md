# 02 — API Management Service (`api-management-service`)

## 1. Authentication & Security

- **Configuration**: `SecurityConfig.java` configures stateless sessions (`SessionCreationPolicy.STATELESS`), disables CSRF, permits `/`, `/index.html`, `/styles.css`, `/app.js`, `/health`, and `/api/auth/login`, and enforces:
  - `/api/platform/**` → `hasRole("PLATFORM_ADMIN")`
  - `/api/tenant/**` → `hasRole("TENANT_ADMIN")`
  - `/api/gateway/**` → `hasRole("GATEWAY_SERVICE")`
- **JWT Contract**: `SecurityConfig` configures `NimbusJwtEncoder` and `NimbusJwtDecoder` with `HmacSHA256` (`MacAlgorithm.HS256`) using `${security.jwt.secret}`. `jwtAuthenticationConverter()` maps the `role` claim to `SimpleGrantedAuthority("ROLE_" + role)`.
- **Login Flow (`AuthenticationService.login`)**:
  - Looks up `ManagementUser` by `username`.
  - Verifies `user.isEnabled()` and `BCryptPasswordEncoder.matches(...)`; otherwise throws `ApiException(401, "Invalid username or password")`.
  - If `user.getOrganization() != null` and `status != OrganizationStatus.ACTIVE`, throws `ApiException(403, "The organization is not active")`.
  - Issues JWT with `issuer="gatekeeper-api-management"`, `subject=username`, `claim("role", role)`, and optional `claim("organizationId", organizationId)`.

## 2. Organization & Tenant Admin Management

- **Controller**: `PlatformOrganizationController` (`/api/platform/organizations`)
  - `POST /api/platform/organizations` — Creates organization (`PENDING` status), enforces case-insensitive name/slug uniqueness.
  - `GET /api/platform/organizations` & `GET /api/platform/organizations/{id}` — Lists/fetches non-deleted organizations.
  - `PUT /api/platform/organizations/{id}` — Updates organization details.
  - `PATCH /api/platform/organizations/{id}/status` — Transitions status (`PENDING`, `ACTIVE`, `SUSPENDED`) and publishes `ORGANIZATION_STATUS_CHANGED` event after commit.
  - `DELETE /api/platform/organizations/{id}` — Soft-deletes organization (`deletedAt` timestamp) and publishes `ORGANIZATION_DELETED` event after commit.
  - `POST /api/platform/organizations/{id}/tenant-admin` — Provisions a `TENANT_ADMIN` user for the organization (enforces `uk_management_users_organization` uniqueness).
  - `GET`, `PUT`, `DELETE /api/platform/organizations/{id}/tenant-admin` — Reads, updates, or hard-deletes the organization's `TENANT_ADMIN` (allowing replacement provisioning).
- **Tenant Self-Service**: `TenantOrganizationController` (`/api/tenant/organization`) allows `TENANT_ADMIN` to view/update their own organization using the JWT `organizationId` claim.

## 3. Route Management, Versioning & Auditing

- **Controller**: `TenantRouteController` (`/api/tenant/routes`)
  - `POST /api/tenant/routes` — Creates `ApiRoute` + `RouteHeaderRule`s. Enforces that `pathPattern` starts with `/{orgSlug}/`.
  - `GET /api/tenant/routes`, `GET /api/tenant/routes/{routeId}`, `PUT /api/tenant/routes/{routeId}`, `PATCH /api/tenant/routes/{routeId}/status`, `DELETE /api/tenant/routes/{routeId}`.
  - `GET /api/tenant/route-versions/{routeId}` — Returns `RouteVersionResponse` history.
  - `GET /api/tenant/audit-records` — Returns `AuditRecordResponse` entries.
- **Versioning & Auditing**:
  - `RouteService` persists `RouteConfigurationVersion` snapshots and `AuditService` persists `ControlPlaneAuditRecord` entries synchronously within the same transaction.
  - Version snapshots survive route deletion.
- **Configuration Events**:
  - `GatewayConfigurationEventService.publish(...)` publishes `GatewayConfigurationChangeEvent` via Spring `ApplicationEventPublisher`.
  - `GatewayConfigurationKafkaPublisher` listens with `@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)` and sends JSON to `${gateway.kafka.configuration-topic}` (`gateway-configuration-events`).

## 4. Gateway Configuration API

- **Controller**: `GatewayConfigurationController` (`GET /api/gateway/routes`), accessible only to `GATEWAY_SERVICE`.
- Returns `List<RouteResponse>` containing only active routes belonging to `ACTIVE` (non-deleted) organizations.
