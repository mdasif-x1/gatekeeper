package in.coder.gatekeeper.analytics.service;

import in.coder.gatekeeper.analytics.dto.responseDto.AnalyticsSummaryResponse;
import in.coder.gatekeeper.analytics.model.AccessEventDocument;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.aggregation.AggregationResults;
import org.springframework.data.mongodb.core.aggregation.MatchOperation;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class AnalyticsService {

    private static final String COLLECTION = "access_events";

    private final MongoTemplate mongoTemplate;

    public AnalyticsService(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    public AnalyticsSummaryResponse getSummary(Long requestedOrgId, Instant from, Instant to,
                                               Authentication authentication) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "'from' must not be after 'to'");
        }

        Long effectiveOrgId = resolveOrganizationId(requestedOrgId, authentication);

        Criteria criteria = new Criteria();
        if (effectiveOrgId != null) {
            criteria = criteria.and("organizationId").is(effectiveOrgId);
        }
        if (from != null && to != null) {
            criteria = criteria.and("occurredAt").gte(from).lte(to);
        } else if (from != null) {
            criteria = criteria.and("occurredAt").gte(from);
        } else if (to != null) {
            criteria = criteria.and("occurredAt").lte(to);
        }

        MatchOperation match = Aggregation.match(criteria);

        Aggregation statusAgg = Aggregation.newAggregation(
                match,
                Aggregation.group("statusCode").count().as("count")
        );
        AggregationResults<Document> statusResults =
                mongoTemplate.aggregate(statusAgg, COLLECTION, Document.class);

        Map<Integer, Long> statusDistribution = new LinkedHashMap<>();
        long totalRequests = 0;
        long successfulRequests = 0;
        long errorRequests = 0;
        for (Document doc : statusResults.getMappedResults()) {
            Integer code = doc.getInteger("_id");
            long count = ((Number) doc.get("count")).longValue();
            if (code != null) {
                statusDistribution.put(code, count);
                if (code < 400) {
                    successfulRequests += count;
                } else {
                    errorRequests += count;
                }
            }
            totalRequests += count;
        }

        Aggregation routeAgg = Aggregation.newAggregation(
                match,
                Aggregation.group("routeId").count().as("count")
        );
        AggregationResults<Document> routeResults =
                mongoTemplate.aggregate(routeAgg, COLLECTION, Document.class);

        Map<String, Long> routeBreakdown = new LinkedHashMap<>();
        for (Document doc : routeResults.getMappedResults()) {
            String route = doc.getString("_id");
            long count = ((Number) doc.get("count")).longValue();
            routeBreakdown.put(route == null ? "unmatched" : route, count);
        }

        Aggregation metricsAgg = Aggregation.newAggregation(
                match,
                Aggregation.group()
                        .avg("durationMs").as("avgDuration")
                        .sum(org.springframework.data.mongodb.core.aggregation.ConditionalOperators
                                .when(Criteria.where("rateLimited").is(true)).then(1).otherwise(0)).as("rateLimitedCount")
                        .sum(org.springframework.data.mongodb.core.aggregation.ConditionalOperators
                                .when(Criteria.where("idempotentReplay").is(true)).then(1).otherwise(0)).as("replayCount")
        );
        Document metricsDoc = mongoTemplate.aggregate(metricsAgg, COLLECTION, Document.class).getUniqueMappedResult();

        double averageDurationMs = 0.0;
        long rateLimitedRequests = 0;
        long idempotentReplays = 0;
        if (metricsDoc != null) {
            Object avg = metricsDoc.get("avgDuration");
            if (avg instanceof Number n) {
                averageDurationMs = n.doubleValue();
            }
            Object rl = metricsDoc.get("rateLimitedCount");
            if (rl instanceof Number n) {
                rateLimitedRequests = n.longValue();
            }
            Object rep = metricsDoc.get("replayCount");
            if (rep instanceof Number n) {
                idempotentReplays = n.longValue();
            }
        }

        return new AnalyticsSummaryResponse(
                effectiveOrgId,
                from,
                to,
                totalRequests,
                successfulRequests,
                errorRequests,
                rateLimitedRequests,
                idempotentReplays,
                averageDurationMs,
                statusDistribution,
                routeBreakdown
        );
    }

    private Long resolveOrganizationId(Long requestedOrgId, Authentication authentication) {
        if (!(authentication instanceof JwtAuthenticationToken jwtAuth)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        String role = jwtAuth.getToken().getClaimAsString("role");
        if ("PLATFORM_ADMIN".equals(role)) {
            return requestedOrgId;
        }
        if ("TENANT_ADMIN".equals(role)) {
            Long jwtOrgId = jwtAuth.getToken().getClaim("organizationId");
            if (jwtOrgId == null) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Tenant organizationId claim is missing");
            }
            if (requestedOrgId != null && !requestedOrgId.equals(jwtOrgId)) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Cannot access another organization's analytics");
            }
            return jwtOrgId;
        }
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Insufficient role for analytics");
    }
}
