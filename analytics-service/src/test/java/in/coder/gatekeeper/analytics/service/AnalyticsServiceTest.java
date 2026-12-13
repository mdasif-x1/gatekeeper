package in.coder.gatekeeper.analytics.service;

import in.coder.gatekeeper.analytics.dto.responseDto.AnalyticsSummaryResponse;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.aggregation.AggregationResults;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AnalyticsServiceTest {

    @Mock
    private MongoTemplate mongoTemplate;

    private AnalyticsService analyticsService;

    @BeforeEach
    void setUp() {
        analyticsService = new AnalyticsService(mongoTemplate);
    }

    private JwtAuthenticationToken jwtAuth(String role, Long orgId) {
        Jwt.Builder builder = Jwt.withTokenValue("tok")
                .header("alg", "HS256")
                .subject("user")
                .claim("role", role);
        if (orgId != null) {
            builder.claim("organizationId", orgId);
        }
        return new JwtAuthenticationToken(builder.build(),
                List.of(new SimpleGrantedAuthority("ROLE_" + role)));
    }

    @Test
    void tenantAdmin_crossTenantQuery_throwsForbidden() {
        JwtAuthenticationToken auth = jwtAuth("TENANT_ADMIN", 1L);
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> analyticsService.getSummary(2L, null, null, auth));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
    }

    @Test
    void tenantAdmin_missingOrganizationIdClaim_throwsForbidden() {
        JwtAuthenticationToken auth = jwtAuth("TENANT_ADMIN", null);
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> analyticsService.getSummary(null, null, null, auth));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
    }

    @Test
    void invalidDateRange_throwsBadRequest() {
        JwtAuthenticationToken auth = jwtAuth("PLATFORM_ADMIN", null);
        Instant from = Instant.parse("2026-12-12T10:00:00Z");
        Instant to = Instant.parse("2026-12-12T09:00:00Z");
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> analyticsService.getSummary(null, from, to, auth));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
    }

    @Test
    void platformAdmin_aggregatesMetricsAndHandlesNullRoute() {
        AggregationResults<Document> statusRes = new AggregationResults<>(
                List.of(new Document("_id", 200).append("count", 3L),
                        new Document("_id", 429).append("count", 1L)),
                new Document());
        AggregationResults<Document> routeRes = new AggregationResults<>(
                List.of(new Document("_id", "orders").append("count", 3L),
                        new Document("_id", null).append("count", 1L)),
                new Document());
        AggregationResults<Document> metricsRes = new AggregationResults<>(
                List.of(new Document("avgDuration", 15.5)
                        .append("rateLimitedCount", 1L)
                        .append("replayCount", 1L)),
                new Document());

        when(mongoTemplate.aggregate(any(Aggregation.class), eq("access_events"), eq(Document.class)))
                .thenReturn(statusRes)
                .thenReturn(routeRes)
                .thenReturn(metricsRes);

        AnalyticsSummaryResponse summary = analyticsService.getSummary(
                null, null, null, jwtAuth("PLATFORM_ADMIN", null));

        assertEquals(4L, summary.getTotalRequests());
        assertEquals(3L, summary.getSuccessfulRequests());
        assertEquals(1L, summary.getErrorRequests());
        assertEquals(1L, summary.getRateLimitedRequests());
        assertEquals(1L, summary.getIdempotentReplays());
        assertEquals(15.5, summary.getAverageDurationMs());
        assertEquals(1L, summary.getRouteBreakdown().get("unmatched"));
    }
}
