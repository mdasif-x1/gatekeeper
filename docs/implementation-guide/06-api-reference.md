# 06 — API Reference

## 1. API Management Service (`http://localhost:8085`)

| Method | Path | Role | Request | Response | Errors | Description |
|---|---|---|---|---|---|---|
| `GET` | `/health` | Public | — | `HealthResponse` | — | Service & DB health |
| `POST` | `/api/auth/login` | Public | `LoginRequest` | `LoginResponse` | `401`, `403` | Authenticate & issue JWT |
| `POST` | `/api/platform/organizations` | `PLATFORM_ADMIN` | `OrganizationRequest` | `OrganizationResponse` | `400`, `409` | Create organization (`PENDING`) |
| `GET` | `/api/platform/organizations` | `PLATFORM_ADMIN` | — | `List<OrganizationResponse>` | `401`, `403` | List non-deleted organizations |
| `GET` | `/api/platform/organizations/{id}` | `PLATFORM_ADMIN` | — | `OrganizationResponse` | `404` | Get organization by ID |
| `PUT` | `/api/platform/organizations/{id}` | `PLATFORM_ADMIN` | `OrganizationRequest` | `OrganizationResponse` | `400`, `404`, `409` | Update organization |
| `PATCH` | `/api/platform/organizations/{id}/status` | `PLATFORM_ADMIN` | `OrganizationStatusRequest` | `OrganizationResponse` | `400`, `404` | Activate/suspend organization |
| `DELETE` | `/api/platform/organizations/{id}` | `PLATFORM_ADMIN` | — | `204 No Content` | `404` | Soft-delete organization |
| `POST` | `/api/platform/organizations/{id}/tenant-admin` | `PLATFORM_ADMIN` | `TenantAdminRequest` | `TenantAdminResponse` | `400`, `404`, `409` | Provision `TENANT_ADMIN` |
| `GET` | `/api/platform/organizations/{id}/tenant-admin` | `PLATFORM_ADMIN` | — | `TenantAdminResponse` | `404` | Get `TENANT_ADMIN` |
| `PUT` | `/api/platform/organizations/{id}/tenant-admin` | `PLATFORM_ADMIN` | `TenantAdminRequest` | `TenantAdminResponse` | `400`, `404`, `409` | Update `TENANT_ADMIN` |
| `DELETE` | `/api/platform/organizations/{id}/tenant-admin` | `PLATFORM_ADMIN` | — | `204 No Content` | `404` | Hard-delete `TENANT_ADMIN` |
| `GET` | `/api/tenant/organization` | `TENANT_ADMIN` | — | `OrganizationResponse` | `401`, `403` | Get own organization |
| `PUT` | `/api/tenant/organization` | `TENANT_ADMIN` | `TenantOrganizationRequest` | `OrganizationResponse` | `400`, `403` | Update own organization |
| `POST` | `/api/tenant/routes` | `TENANT_ADMIN` | `RouteRequest` | `RouteResponse` | `400`, `403`, `409` | Create route |
| `GET` | `/api/tenant/routes` | `TENANT_ADMIN` | — | `List<RouteResponse>` | `403` | List tenant routes |
| `GET` | `/api/tenant/routes/{routeId}` | `TENANT_ADMIN` | — | `RouteResponse` | `404` | Get tenant route |
| `PUT` | `/api/tenant/routes/{routeId}` | `TENANT_ADMIN` | `RouteRequest` | `RouteResponse` | `400`, `404` | Update tenant route |
| `PATCH` | `/api/tenant/routes/{routeId}/status` | `TENANT_ADMIN` | `RouteStatusRequest` | `RouteResponse` | `400`, `404` | Activate/deactivate route |
| `DELETE` | `/api/tenant/routes/{routeId}` | `TENANT_ADMIN` | — | `204 No Content` | `404` | Delete route (keeps versions) |
| `GET` | `/api/tenant/route-versions/{routeId}` | `TENANT_ADMIN` | — | `List<RouteVersionResponse>` | `404` | Route version history |
| `GET` | `/api/tenant/audit-records` | `TENANT_ADMIN` | — | `List<AuditRecordResponse>` | `403` | Tenant audit records |
| `GET` | `/api/gateway/routes` | `GATEWAY_SERVICE` | — | `List<RouteResponse>` | `401`, `403` | Active routes for active orgs |

## 2. Smart Gateway Service (`http://localhost:8083` / `8080`)

| Method | Path | Auth | Errors | Description |
|---|---|---|---|---|
| `GET` | `/health` | Public | — | Gateway health |
| `ANY` | `/**` | Public (route-matched) | `400`, `404`, `405`, `409`, `422`, `429`, `502`, `503`, `504` | Dynamic reverse-proxy pipeline |

## 3. Analytics Service (`http://localhost:8082`)

| Method | Path | Role | Response | Errors | Description |
|---|---|---|---|---|---|
| `GET` | `/health` | Public | `HealthResponse` | — | Analytics health |
| `GET` | `/api/analytics/summary` | `TENANT_ADMIN`, `PLATFORM_ADMIN` | `AnalyticsSummaryResponse` | `400`, `401`, `403` | Aggregated access summary |
