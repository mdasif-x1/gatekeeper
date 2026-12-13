package in.coder.gatekeeper.gateway.service;

import in.coder.gatekeeper.gateway.dto.GatewayAccessEvent;
import in.coder.gatekeeper.gateway.dto.GatewayErrorResponse;
import in.coder.gatekeeper.gateway.dto.GatewayRoute;
import in.coder.gatekeeper.gateway.dto.HeaderRule;
import in.coder.gatekeeper.gateway.event.AccessEventPublisher;
import in.coder.gatekeeper.gateway.exception.GatewayPolicyException;
import in.coder.gatekeeper.gateway.model.CompiledRoute;
import in.coder.gatekeeper.gateway.model.IdempotencyRecord;
import in.coder.gatekeeper.gateway.model.RateLimitResult;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import in.coder.gatekeeper.gateway.config.SsrfDnsResolver;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.util.Timeout;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class GatewayService {

    private static final Set<String> HOP_BY_HOP_HEADERS = Set.of(
            "connection", "keep-alive", "proxy-authenticate", "proxy-authorization",
            "te", "trailers", "transfer-encoding", "upgrade", "host", "content-length"
    );

    private final RouteRegistry routeRegistry;
    private final ObjectMapper objectMapper;
    private final RateLimitService rateLimitService;
    private final IdempotencyService idempotencyService;
    private final AccessEventPublisher accessEventPublisher;
    private final boolean allowPrivateDestinations;
    private final Map<Integer, RestClient> restClientsByTimeout = new ConcurrentHashMap<>();

    public GatewayService(RouteRegistry routeRegistry, ObjectMapper objectMapper,
                          RateLimitService rateLimitService, IdempotencyService idempotencyService,
                          AccessEventPublisher accessEventPublisher) {
        this(routeRegistry, objectMapper, rateLimitService, idempotencyService, accessEventPublisher, true);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public GatewayService(RouteRegistry routeRegistry, ObjectMapper objectMapper,
                          RateLimitService rateLimitService, IdempotencyService idempotencyService,
                          AccessEventPublisher accessEventPublisher,
                          @org.springframework.beans.factory.annotation.Value("${gatekeeper.security.ssrf.allow-private:true}") boolean allowPrivateDestinations) {
        this.routeRegistry = routeRegistry;
        this.objectMapper = objectMapper;
        this.rateLimitService = rateLimitService;
        this.idempotencyService = idempotencyService;
        this.accessEventPublisher = accessEventPublisher;
        this.allowPrivateDestinations = allowPrivateDestinations;
    }

    public ResponseEntity<byte[]> handle(HttpServletRequest request) {
        long startedAt = System.nanoTime();
        String correlationId = correlationId(request);
        Long organizationId = null;
        String routeId = null;
        String outcome = "INTERNAL_ERROR";
        int statusCode = HttpStatus.INTERNAL_SERVER_ERROR.value();
        boolean rateLimited = false;
        boolean idempotentReplay = false;

        try {
            Optional<CompiledRoute> matchedRoute = routeRegistry.find(request.getRequestURI());

            if (!matchedRoute.isPresent()) {
                outcome = "ROUTE_NOT_FOUND";
                statusCode = HttpStatus.NOT_FOUND.value();
                return error(HttpStatus.NOT_FOUND, "No active route matches this request",
                        correlationId, null);
            }

            CompiledRoute compiledRoute = matchedRoute.get();
            GatewayRoute route = compiledRoute.getGatewayRoute();
            organizationId = route.getOrganizationId();
            routeId = route.getRouteId();

            if (!route.getAllowedMethods().contains(request.getMethod())) {
                outcome = "METHOD_NOT_ALLOWED";
                statusCode = HttpStatus.METHOD_NOT_ALLOWED.value();
                HttpHeaders headers = new HttpHeaders();
                headers.set(HttpHeaders.ALLOW, String.join(", ", route.getAllowedMethods()));

                return error(HttpStatus.METHOD_NOT_ALLOWED, "HTTP method is not allowed for this route",
                        correlationId, headers);
            }

            // Checking Rate Limiting
            RateLimitResult rateLimit;
            try {
                rateLimit = rateLimitService.check(route, request.getRemoteAddr());
            } catch (GatewayPolicyException ex) {
                outcome = ex.getOutcome();
                statusCode = ex.getStatus().value();
                return error(ex.getStatus(), ex.getMessage(), correlationId, null);
            }
            HttpHeaders policyHeaders = rateLimitHeaders(rateLimit);

            if (!rateLimit.isAllowed()) {
                rateLimited = true;
                outcome = "RATE_LIMITED";
                statusCode = HttpStatus.TOO_MANY_REQUESTS.value();
                policyHeaders.set(HttpHeaders.RETRY_AFTER,
                        String.valueOf(rateLimit.getRetryAfterSeconds()));

                return error(HttpStatus.TOO_MANY_REQUESTS, "Rate limit exceeded",
                        correlationId, policyHeaders);
            }

            byte[] requestBody = readRequestBody(request);
            boolean idempotent = route.isIdempotencyEnabled() && "POST".equals(request.getMethod());
            String idempotencyRedisKey = null;
            String ownerToken = null;
            String requestHash = null;

            if (idempotent) {
                try {
                    String key = idempotencyService.validateKey(request.getHeader(IdempotencyService.IDEMPOTENCY_KEY_HEADER));
                    idempotencyRedisKey = idempotencyService.buildRedisKey(route.getOrganizationId(), route.getRouteId(), key);
                    requestHash = idempotencyService.computeRequestFingerprint(
                            request.getMethod(), route.getOrganizationId(), route.getRouteId(),
                            request.getRequestURI(), request.getQueryString(), request.getContentType(), requestBody);
                    long processingTtl = idempotencyService.calculateProcessingTtlSeconds(route.getResponseTimeoutMs());
                    IdempotencyService.AcquireResult acquireResult = idempotencyService.acquireOrInspect(
                            idempotencyRedisKey, requestHash, processingTtl);
                    if (!acquireResult.isAcquired()) {
                        idempotentReplay = true;
                        outcome = "REPLAYED";
                        ResponseEntity<byte[]> replay = replayResponse(acquireResult.getReplayRecord(), correlationId, policyHeaders);
                        statusCode = replay.getStatusCode().value();
                        return replay;
                    }
                    ownerToken = acquireResult.getOwnerToken();
                } catch (GatewayPolicyException ex) {
                    outcome = ex.getOutcome();
                    statusCode = ex.getStatus().value();
                    return error(ex.getStatus(), ex.getMessage(), correlationId, policyHeaders);
                }
            }

            URI targetUri = buildTargetUri(compiledRoute, request);
            HttpHeaders outboundHeaders = buildOutboundHeaders(request, route, correlationId);
            HttpMethod method = HttpMethod.valueOf(request.getMethod());
            int timeoutMs = route.getResponseTimeoutMs() != null && route.getResponseTimeoutMs() > 0
                    ? route.getResponseTimeoutMs()
                    : 5000;

            RestClient restClient = restClientsByTimeout.computeIfAbsent(timeoutMs, this::createRestClient);

            try {
                final boolean isIdempotent = idempotent;
                final String finalRedisKey = idempotencyRedisKey;
                final String finalOwnerToken = ownerToken;
                final String finalRequestHash = requestHash;

                ResponseEntity<byte[]> backendResponse = restClient.method(method)
                        .uri(targetUri)
                        .headers(h -> h.addAll(outboundHeaders))
                        .body(requestBody)
                        .exchange((clientRequest, clientResponse) -> {
                            HttpStatusCode sc = clientResponse.getStatusCode();
                            byte[] responseBody = clientResponse.getBody().readAllBytes();
                            HttpHeaders transformedHeaders = buildTransformedResponseHeaders(
                                    clientResponse.getHeaders(), route);

                            if (isIdempotent) {
                                if (idempotencyService.isCacheableStatus(sc.value())) {
                                    Map<String, List<String>> storableHeaders = toStorableHeaders(transformedHeaders);
                                    idempotencyService.complete(finalRedisKey, finalOwnerToken, finalRequestHash,
                                            sc.value(), storableHeaders, responseBody);
                                } else {
                                    idempotencyService.release(finalRedisKey, finalOwnerToken);
                                }
                            }

                            HttpHeaders finalHeaders = applyProtectedGatewayHeaders(
                                    transformedHeaders, correlationId, policyHeaders);
                            return ResponseEntity.status(sc)
                                    .headers(finalHeaders)
                                    .body(responseBody);
                        });
                outcome = "FORWARDED";
                statusCode = backendResponse.getStatusCode().value();
                return backendResponse;
            } catch (GatewayPolicyException ex) {
                outcome = ex.getOutcome();
                statusCode = ex.getStatus().value();
                return error(ex.getStatus(), ex.getMessage(), correlationId, policyHeaders);
            } catch (ResourceAccessException ex) {
                if (idempotent && idempotencyRedisKey != null && ownerToken != null) {
                    idempotencyService.release(idempotencyRedisKey, ownerToken);
                }
                if (isTimeout(ex)) {
                    outcome = "GATEWAY_TIMEOUT";
                    statusCode = HttpStatus.GATEWAY_TIMEOUT.value();
                    return error(HttpStatus.GATEWAY_TIMEOUT, "Backend service timed out",
                            correlationId, policyHeaders);
                }
                outcome = "BAD_GATEWAY";
                statusCode = HttpStatus.BAD_GATEWAY.value();
                return error(HttpStatus.BAD_GATEWAY, "Backend service is unreachable",
                        correlationId, policyHeaders);
            } catch (RuntimeException ex) {
                if (idempotent && idempotencyRedisKey != null && ownerToken != null) {
                    idempotencyService.release(idempotencyRedisKey, ownerToken);
                }
                throw ex;
            }
        } finally {
            long durationMs = Math.max(0L, (System.nanoTime() - startedAt) / 1_000_000L);
            accessEventPublisher.publish(new GatewayAccessEvent(
                    UUID.randomUUID().toString(),
                    correlationId,
                    organizationId,
                    routeId,
                    request.getMethod(),
                    request.getRequestURI(),
                    statusCode,
                    outcome,
                    durationMs,
                    rateLimited,
                    idempotentReplay,
                    Instant.now()
            ));
        }
    }

    private RestClient createRestClient(int timeoutMs) {
        int connectTimeoutMs = Math.min(timeoutMs, 5000);
        ConnectionConfig connectionConfig = ConnectionConfig.custom()
                .setConnectTimeout(Timeout.ofMilliseconds(connectTimeoutMs))
                .build();
        RequestConfig requestConfig = RequestConfig.custom()
                .setResponseTimeout(Timeout.ofMilliseconds(timeoutMs))
                .build();
        CloseableHttpClient httpClient = HttpClients.custom()
                .setConnectionManager(PoolingHttpClientConnectionManagerBuilder.create()
                        .setDnsResolver(new SsrfDnsResolver(allowPrivateDestinations))
                        .setDefaultConnectionConfig(connectionConfig)
                        .build())
                .setDefaultRequestConfig(requestConfig)
                .disableRedirectHandling()
                .build();
        return RestClient.builder()
                .requestFactory(new HttpComponentsClientHttpRequestFactory(httpClient))
                .build();
    }

    private URI buildTargetUri(CompiledRoute compiledRoute, HttpServletRequest request) {
        GatewayRoute route = compiledRoute.getGatewayRoute();
        String baseUrl = trimTrailingSlash(route.getTargetBaseUrl());
        String targetPrefix = ensureLeadingSlash(route.getTargetPathPrefix());

        String requestUri = request.getRequestURI();
        String sourcePrefix = compiledRoute.getSourcePathPrefix();
        String suffix = "";
        if (sourcePrefix != null && !sourcePrefix.isEmpty() && requestUri.startsWith(sourcePrefix)) {
            suffix = requestUri.substring(sourcePrefix.length());
        } else {
            suffix = requestUri;
        }

        String combinedPath;
        if (targetPrefix.equals("/")) {
            combinedPath = suffix.isEmpty() ? "/" : ensureLeadingSlash(suffix);
        } else if (suffix.isEmpty()) {
            combinedPath = targetPrefix;
        } else {
            combinedPath = trimTrailingSlash(targetPrefix) + ensureLeadingSlash(suffix);
        }

        StringBuilder url = new StringBuilder(baseUrl).append(combinedPath);
        if (request.getQueryString() != null && !request.getQueryString().isEmpty()) {
            url.append('?').append(request.getQueryString());
        }
        return URI.create(url.toString());
    }

    private HttpHeaders buildOutboundHeaders(HttpServletRequest request, GatewayRoute route, String correlationId) {
        Set<String> connectionNominated = parseConnectionHeaders(request.getHeaders(HttpHeaders.CONNECTION));
        HttpHeaders headers = new HttpHeaders();
        Enumeration<String> names = request.getHeaderNames();
        if (names != null) {
            while (names.hasMoreElements()) {
                String name = names.nextElement();
                String lower = name.toLowerCase(Locale.ROOT);
                if (HOP_BY_HOP_HEADERS.contains(lower) || connectionNominated.contains(lower)) {
                    continue;
                }
                List<String> values = Collections.list(request.getHeaders(name));
                headers.addAll(name, values);
            }
        }
        applyHeaderRules(headers, route.getHeaderRules(), "REQUEST");
        headers.set("X-Correlation-ID", correlationId);
        return headers;
    }

    private HttpHeaders buildTransformedResponseHeaders(HttpHeaders backendHeaders, GatewayRoute route) {
        Set<String> connectionNominated = parseConnectionHeaders(
                backendHeaders.get(HttpHeaders.CONNECTION) == null
                        ? Collections.emptyEnumeration()
                        : Collections.enumeration(backendHeaders.get(HttpHeaders.CONNECTION)));

        HttpHeaders headers = new HttpHeaders();
        backendHeaders.forEach((name, values) -> {
            String lower = name.toLowerCase(Locale.ROOT);
            if (!HOP_BY_HOP_HEADERS.contains(lower) && !connectionNominated.contains(lower)) {
                headers.addAll(name, values);
            }
        });
        applyHeaderRules(headers, route.getHeaderRules(), "RESPONSE");
        return headers;
    }

    private HttpHeaders applyProtectedGatewayHeaders(HttpHeaders headers, String correlationId,
                                                     HttpHeaders policyHeaders) {
        headers.set("X-Correlation-ID", correlationId);
        if (policyHeaders != null) {
            policyHeaders.forEach((name, values) -> headers.put(name, values));
        }
        return headers;
    }

    private Map<String, List<String>> toStorableHeaders(HttpHeaders headers) {
        Map<String, List<String>> map = new LinkedHashMap<>();
        headers.forEach((name, values) -> {
            String lower = name.toLowerCase(Locale.ROOT);
            if (!lower.equals("x-correlation-id") && !lower.startsWith("x-ratelimit-")) {
                map.put(name, List.copyOf(values));
            }
        });
        return map;
    }

    private ResponseEntity<byte[]> replayResponse(IdempotencyRecord record, String correlationId,
                                                  HttpHeaders policyHeaders) {
        HttpHeaders headers = new HttpHeaders();
        if (record.getHeaders() != null) {
            record.getHeaders().forEach(headers::addAll);
        }
        applyProtectedGatewayHeaders(headers, correlationId, policyHeaders);
        byte[] body = record.getBodyBase64() == null
                ? new byte[0]
                : Base64.getDecoder().decode(record.getBodyBase64());
        return ResponseEntity.status(record.getStatusCode())
                .headers(headers)
                .body(body);
    }

    private void applyHeaderRules(HttpHeaders headers, List<HeaderRule> rules, String direction) {
        if (rules == null) {
            return;
        }
        for (HeaderRule rule : rules) {
            if (!direction.equalsIgnoreCase(rule.getDirection()) || rule.getHeaderName() == null) {
                continue;
            }
            if ("ADD".equalsIgnoreCase(rule.getAction())) {
                headers.set(rule.getHeaderName(), rule.getHeaderValue() == null ? "" : rule.getHeaderValue());
            } else if ("REMOVE".equalsIgnoreCase(rule.getAction())) {
                headers.remove(rule.getHeaderName());
            }
        }
    }

    private Set<String> parseConnectionHeaders(Enumeration<String> connectionValues) {
        Set<String> nominated = new HashSet<>();
        if (connectionValues == null) {
            return nominated;
        }
        while (connectionValues.hasMoreElements()) {
            String headerVal = connectionValues.nextElement();
            if (headerVal != null) {
                for (String token : headerVal.split(",")) {
                    String trimmed = token.trim().toLowerCase(Locale.ROOT);
                    if (!trimmed.isEmpty()) {
                        nominated.add(trimmed);
                    }
                }
            }
        }
        return nominated;
    }

    private byte[] readRequestBody(HttpServletRequest request) {
        try {
            return request.getInputStream().readAllBytes();
        } catch (IOException ex) {
            return new byte[0];
        }
    }

    private boolean isTimeout(Throwable ex) {
        Throwable current = ex;
        while (current != null) {
            if (current instanceof SocketTimeoutException || current instanceof java.net.http.HttpTimeoutException) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private String trimTrailingSlash(String value) {
        if (value == null) {
            return "";
        }
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    private String ensureLeadingSlash(String value) {
        if (value == null || value.isEmpty()) {
            return "/";
        }
        return value.startsWith("/") ? value : "/" + value;
    }

    private String correlationId(HttpServletRequest request) {
        String correlationId = request.getHeader("X-Correlation-ID");

        if (correlationId == null || correlationId.trim().isEmpty()) {
            return UUID.randomUUID().toString();
        }
        return correlationId;
    }

    private HttpHeaders rateLimitHeaders(RateLimitResult result) {
        HttpHeaders headers = new HttpHeaders();
        if (result.getLimit() > 0) {
            headers.set("X-RateLimit-Limit", String.valueOf(result.getLimit()));
            headers.set("X-RateLimit-Remaining", String.valueOf(result.getRemaining()));
        }
        return headers;
    }

    private ResponseEntity<byte[]> error(HttpStatus status,
                                         String message,
                                         String correlationId,
                                         HttpHeaders additionalHeaders) {

        GatewayErrorResponse response = new GatewayErrorResponse(status.value(), message,
                correlationId, LocalDateTime.now());

        HttpHeaders headers = additionalHeaders == null ? new HttpHeaders() : additionalHeaders;

        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-Correlation-ID", correlationId);

        return ResponseEntity.status(status).headers(headers)
                .body(objectMapper.writeValueAsString(response).getBytes(StandardCharsets.UTF_8));
    }
}
