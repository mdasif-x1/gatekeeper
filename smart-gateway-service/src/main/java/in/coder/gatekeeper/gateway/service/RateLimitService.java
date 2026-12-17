package in.coder.gatekeeper.gateway.service;

import in.coder.gatekeeper.gateway.dto.GatewayRoute;
import in.coder.gatekeeper.gateway.exception.GatewayPolicyException;
import in.coder.gatekeeper.gateway.model.RateLimitResult;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.UUID;

@Service
public class RateLimitService {

    private static final long WINDOW_SECONDS = 60;
    private static final long WINDOW_MILLIS = WINDOW_SECONDS * 1000L;

    private final StringRedisTemplate redisTemplate;
    private final DefaultRedisScript<String> rateLimitScript;

    public RateLimitService(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;

        this.rateLimitScript = new DefaultRedisScript<>();
        this.rateLimitScript.setResultType(String.class);
        this.rateLimitScript.setScriptText(
                "local now = tonumber(ARGV[1]); " +
                        "local window = tonumber(ARGV[2]); " +
                        "local limit = tonumber(ARGV[3]); " +
                        "local member = ARGV[4]; " +
                        "local cutoff = now - window; " +
                        "redis.call('ZREMRANGEBYSCORE', KEYS[1], '-inf', cutoff); " +
                        "local count = redis.call('ZCARD', KEYS[1]); " +
                        "if count < limit then " +
                        "  redis.call('ZADD', KEYS[1], now, member); " +
                        "  redis.call('PEXPIRE', KEYS[1], window); " +
                        "  return '1:' .. tostring(limit - count - 1) .. ':0'; " +
                        "else " +
                        "  local oldest = redis.call('ZRANGE', KEYS[1], 0, 0, 'WITHSCORES'); " +
                        "  local retryAfterSec = 1; " +
                        "  if #oldest >= 2 then " +
                        "    local retryMs = tonumber(oldest[2]) + window - now; " +
                        "    retryAfterSec = math.max(1, math.ceil(retryMs / 1000)); " +
                        "  end; " +
                        "  redis.call('PEXPIRE', KEYS[1], window); " +
                        "  return '0:0:' .. tostring(retryAfterSec); " +
                        "end;");
    }

    public RateLimitResult check(GatewayRoute route, String clientIp) {
        if (route.getRequestsPerMinute() == null) {
            return RateLimitResult.skipped();
        }

        String key = "gateway:rate:" + route.getOrganizationId() + ":" + route.getRouteId() + ":" +
                clientIp.replace(':', '_');
        long limit = route.getRequestsPerMinute();
        long nowMs = System.currentTimeMillis();
        String member = nowMs + "-" + UUID.randomUUID();

        try {
            String result = redisTemplate.execute(
                    rateLimitScript,
                    Collections.singletonList(key),
                    String.valueOf(nowMs),
                    String.valueOf(WINDOW_MILLIS),
                    String.valueOf(limit),
                    member);

            if (result == null || !result.contains(":")) {
                throw unavailable();
            }

            String[] values = result.split(":");
            if (values.length < 3) {
                throw unavailable();
            }

            boolean allowed = "1".equals(values[0]);
            long remaining = Math.max(Long.parseLong(values[1]), 0);
            long retryAfter = Long.parseLong(values[2]);

            return new RateLimitResult(allowed, limit, remaining, retryAfter);
        }
        catch(GatewayPolicyException exception) {
            throw exception;
        }
        catch(Exception exception) {
            throw unavailable();
        }
    }

    private GatewayPolicyException unavailable() {
        return new GatewayPolicyException(HttpStatus.SERVICE_UNAVAILABLE,
                "Rate limiting is temporarily unavailable", "POLICY_UNAVAILABLE");
    }
}
