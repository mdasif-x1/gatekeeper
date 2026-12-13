# 07 — End-to-End Architecture & Flows

## 1. Three-Service Architecture
```mermaid
flowchart LR
    U["Client"] --> M["api-management-service (8085)"]
    U --> G["smart-gateway-service (8083)"]
    U --> A["analytics-service (8082)"]
    M --> MySQL[("MySQL")]
    M --> Kafka["Kafka"]
    Kafka --> G
    G --> Redis[("Redis")]
    G --> B["Backend"]
    G --> Kafka
    Kafka --> A
    A --> Mongo[("MongoDB")]
```

## 2. Authentication Flow
```mermaid
sequenceDiagram
    Client->>AuthenticationController: POST /api/auth/login
    AuthenticationController->>AuthenticationService: login(request)
    AuthenticationService->>ManagementUserRepository: findByUsername()
    AuthenticationService->>PasswordEncoder: matches()
    AuthenticationService->>JwtEncoder: encode(HS256, role, organizationId)
    AuthenticationService-->>Client: LoginResponse(token, role, organizationId)
```

## 3. Organization & Tenant Admin Provisioning
```mermaid
sequenceDiagram
    PlatformAdmin->>PlatformOrganizationController: POST /api/platform/organizations
    PlatformAdmin->>PlatformOrganizationController: PATCH /status (ACTIVE)
    PlatformOrganizationController->>GatewayConfigurationEventService: publish(ORGANIZATION_STATUS_CHANGED)
    PlatformAdmin->>PlatformOrganizationController: POST /tenant-admin
```

## 4. Route Creation & Versioning
```mermaid
sequenceDiagram
    TenantAdmin->>TenantRouteController: POST /api/tenant/routes
    TenantRouteController->>RouteService: create()
    RouteService->>ApiRouteRepository: save(route + headerRules)
    RouteService->>RouteConfigurationVersionRepository: save(snapshot)
    RouteService->>AuditService: record()
    RouteService->>GatewayConfigurationEventService: publish(ROUTE_CREATED)
```

## 5. Management-to-Gateway Configuration Sync
```mermaid
sequenceDiagram
    RouteService->>GatewayConfigurationKafkaPublisher: AFTER_COMMIT event
    GatewayConfigurationKafkaPublisher->>Kafka: send(gateway-configuration-events)
    Kafka->>ConfigurationEventConsumer: @KafkaListener
    ConfigurationEventConsumer->>GatewayConfigurationLoader: refresh()
    GatewayConfigurationLoader->>ManagementApiClient: GET /api/gateway/routes
    GatewayConfigurationLoader->>RouteRegistry: replaceAll(routes)
```

## 6. Gateway Request-Processing Pipeline
```mermaid
flowchart TD
    Req["Incoming Request"] --> Corr["Correlation ID"]
    Corr --> Match["RouteRegistry.find()"]
    Match -->|Miss| E404["404 Not Found"]
    Match -->|Hit| Method["Allowed Method Check"]
    Method -->|Disallowed| E405["405 Method Not Allowed"]
    Method -->|Allowed| RL["RateLimitService.check()"]
    RL -->|Exceeded| E429["429 Too Many Requests"]
    RL -->|OK| Idem["IdempotencyService (POST)"]
    Idem -->|Forward| Proxy["RestClient Forward"]
    Proxy --> Resp["Response + AccessEventPublisher"]
```

## 7. Redis Rate-Limiting Flow
```mermaid
sequenceDiagram
    GatewayService->>RateLimitService: check(route, clientIp)
    RateLimitService->>Redis: EVAL rateLimitScript (INCR + EXPIRE + TTL)
    Redis-->>RateLimitService: current:ttl
    RateLimitService-->>GatewayService: RateLimitResult(allowed, remaining, reset)
```

## 8. Idempotency & Replay Flow
```mermaid
sequenceDiagram
    GatewayService->>IdempotencyService: acquire(orgId, routeId, key, bodyHash)
    IdempotencyService->>Redis: SET NX EX (PROCESSING)
    alt New Key
        GatewayService->>Backend: Forward POST
        GatewayService->>IdempotencyService: complete(status, headers, body)
    else Duplicate Key (COMPLETED & same hash)
        IdempotencyService-->>GatewayService: Replay cached response
    else Duplicate Key (different hash)
        GatewayService-->>Client: 422 Unprocessable Entity
    end
```

## 9. Gateway Access-Event to Analytics Pipeline
```mermaid
sequenceDiagram
    GatewayService->>AccessEventPublisher: publish(GatewayAccessEvent)
    AccessEventPublisher->>Kafka: send(gateway-access-events)
    Kafka->>AccessEventConsumer: consume(payload)
    AccessEventConsumer->>AccessEventRepository: save(AccessEventDocument)
```

## 10. Analytics Authentication & Tenant Isolation
```mermaid
sequenceDiagram
    Client->>AnalyticsController: GET /api/analytics/summary (JWT)
    AnalyticsController->>AnalyticsService: getSummary(requestedOrgId, auth)
    AnalyticsService->>AnalyticsService: resolveOrganizationId()
    alt TENANT_ADMIN cross-tenant
        AnalyticsService-->>Client: 403 Forbidden
    else Authorized
        AnalyticsService->>MongoTemplate: aggregate(access_events)
        AnalyticsService-->>Client: AnalyticsSummaryResponse
    end
```
