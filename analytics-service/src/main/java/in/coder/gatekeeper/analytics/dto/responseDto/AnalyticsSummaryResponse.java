package in.coder.gatekeeper.analytics.dto.responseDto;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.time.Instant;
import java.util.Map;

@Getter
@AllArgsConstructor
public class AnalyticsSummaryResponse {

    private Long organizationId;
    private Instant from;
    private Instant to;
    private long totalRequests;
    private long successfulRequests;
    private long errorRequests;
    private long rateLimitedRequests;
    private long idempotentReplays;
    private double averageDurationMs;
    private Map<Integer, Long> statusDistribution;
    private Map<String, Long> routeBreakdown;
}
