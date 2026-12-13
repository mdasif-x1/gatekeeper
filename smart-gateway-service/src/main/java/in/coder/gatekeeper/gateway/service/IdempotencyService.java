package in.coder.gatekeeper.gateway.service;

import in.coder.gatekeeper.gateway.exception.GatewayPolicyException;
import in.coder.gatekeeper.gateway.model.IdempotencyRecord;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class IdempotencyService {

    public static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";
    public static final long COMPLETED_TTL_SECONDS = 86400L;
    private static final int MAX_KEY_LENGTH = 255;
    private static final int MAX_ACQUIRE_ATTEMPTS = 3;

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final DefaultRedisScript<Long> completeScript;
    private final DefaultRedisScript<Long> releaseScript;

    public IdempotencyService(StringRedisTemplate redisTemplate, ObjectMapper objectMapper) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;

        // Atomic compare-and-set: only the owner of a PROCESSING record may transition it to COMPLETED
        this.completeScript = new DefaultRedisScript<>();
        this.completeScript.setResultType(Long.class);
        this.completeScript.setScriptText(
                "local cur = redis.call('GET', KEYS[1]); " +
                        "if not cur then return 0; end; " +
                        "if string.find(cur, '\"state\":\"PROCESSING\"', 1, true) and " +
                        "string.find(cur, '\"ownerToken\":\"' .. ARGV[1] .. '\"', 1, true) then " +
                        "redis.call('SET', KEYS[1], ARGV[2], 'EX', tonumber(ARGV[3])); return 1; end; " +
                        "return 0;"
        );

        // Atomic compare-and-delete: only the owner of a PROCESSING record may delete it
        this.releaseScript = new DefaultRedisScript<>();
        this.releaseScript.setResultType(Long.class);
        this.releaseScript.setScriptText(
                "local cur = redis.call('GET', KEYS[1]); " +
                        "if not cur then return 0; end; " +
                        "if string.find(cur, '\"state\":\"PROCESSING\"', 1, true) and " +
                        "string.find(cur, '\"ownerToken\":\"' .. ARGV[1] .. '\"', 1, true) then " +
                        "return redis.call('DEL', KEYS[1]); end; " +
                        "return 0;"
        );
    }

    public String validateKey(String rawKey) {
        if (rawKey == null || rawKey.trim().isEmpty()) {
            throw new GatewayPolicyException(HttpStatus.BAD_REQUEST,
                    "Idempotency-Key header is required", "IDEMPOTENCY_KEY_MISSING");
        }
        String trimmed = rawKey.trim();
        if (trimmed.length() > MAX_KEY_LENGTH) {
            throw new GatewayPolicyException(HttpStatus.BAD_REQUEST,
                    "Idempotency-Key header is invalid", "IDEMPOTENCY_KEY_INVALID");
        }
        return trimmed;
    }

    public String buildRedisKey(Long organizationId, String routeId, String trimmedKey) {
        return "gateway:idempotency:" + organizationId + ":" + routeId + ":" + sha256Hex(trimmedKey.getBytes(StandardCharsets.UTF_8));
    }

    public String computeRequestFingerprint(String method, Long organizationId, String routeId,
                                            String path, String queryString, String contentType, byte[] body) {
        String bodyHash = sha256Hex(body == null ? new byte[0] : body);
        List<String> components = List.of(
                method == null ? "" : method,
                organizationId == null ? "" : String.valueOf(organizationId),
                routeId == null ? "" : routeId,
                path == null ? "" : path,
                queryString == null ? "" : queryString,
                contentType == null ? "" : contentType,
                bodyHash
        );
        String serialized = objectMapper.writeValueAsString(components);
        return sha256Hex(serialized.getBytes(StandardCharsets.UTF_8));
    }

    public long calculateProcessingTtlSeconds(Integer responseTimeoutMs) {
        long timeoutMs = (responseTimeoutMs != null && responseTimeoutMs > 0) ? responseTimeoutMs : 5000L;
        long ceilSeconds = (timeoutMs + 999L) / 1000L;
        return Math.max(30L, ceilSeconds + 10L);
    }

    public AcquireResult acquireOrInspect(String redisKey, String requestHash, long processingTtlSeconds) {
        String ownerToken = UUID.randomUUID().toString();
        IdempotencyRecord processingRecord = new IdempotencyRecord(
                "PROCESSING", ownerToken, requestHash, 0, null, null);
        String processingJson = objectMapper.writeValueAsString(processingRecord);

        for (int attempt = 0; attempt < MAX_ACQUIRE_ATTEMPTS; attempt++) {
            try {
                Boolean acquired = redisTemplate.opsForValue().setIfAbsent(
                        redisKey, processingJson, Duration.ofSeconds(processingTtlSeconds));
                if (Boolean.TRUE.equals(acquired)) {
                    return AcquireResult.acquired(ownerToken);
                }

                String existingJson = redisTemplate.opsForValue().get(redisKey);
                if (existingJson == null) {
                    continue;
                }

                IdempotencyRecord existing = parseRecord(existingJson);
                if ("PROCESSING".equals(existing.getState())) {
                    throw new GatewayPolicyException(HttpStatus.CONFLICT,
                            "A request with this Idempotency-Key is currently in progress",
                            "IDEMPOTENCY_IN_PROGRESS");
                }
                if ("COMPLETED".equals(existing.getState())) {
                    if (!requestHash.equals(existing.getRequestHash())) {
                        throw new GatewayPolicyException(HttpStatus.UNPROCESSABLE_ENTITY,
                                "Idempotency-Key was already used with a different request",
                                "IDEMPOTENCY_KEY_REUSED");
                    }
                    return AcquireResult.replay(existing);
                }
                throw unavailable();
            } catch (GatewayPolicyException ex) {
                throw ex;
            } catch (Exception ex) {
                throw unavailable();
            }
        }
        throw unavailable();
    }

    public void complete(String redisKey, String ownerToken, String requestHash,
                         int statusCode, Map<String, List<String>> headers, byte[] body) {
        try {
            String bodyBase64 = Base64.getEncoder().encodeToString(body == null ? new byte[0] : body);
            IdempotencyRecord completed = new IdempotencyRecord(
                    "COMPLETED", ownerToken, requestHash, statusCode, headers, bodyBase64);
            String completedJson = objectMapper.writeValueAsString(completed);

            redisTemplate.execute(completeScript, Collections.singletonList(redisKey),
                    ownerToken, completedJson, String.valueOf(COMPLETED_TTL_SECONDS));
        } catch (Exception ex) {
            throw unavailable();
        }
    }

    public void release(String redisKey, String ownerToken) {
        try {
            redisTemplate.execute(releaseScript, Collections.singletonList(redisKey), ownerToken);
        } catch (Exception ex) {
            // Best-effort atomic cleanup; processing key will expire via TTL
        }
    }

    public boolean isCacheableStatus(int statusCode) {
        if (statusCode >= 200 && statusCode < 300) {
            return true;
        }
        if (statusCode >= 400 && statusCode < 500) {
            return statusCode != 408 && statusCode != 425 && statusCode != 429;
        }
        return false;
    }

    private IdempotencyRecord parseRecord(String json) {
        try {
            IdempotencyRecord record = objectMapper.readValue(json, IdempotencyRecord.class);
            if (record == null || record.getState() == null || record.getRequestHash() == null) {
                throw unavailable();
            }
            return record;
        } catch (GatewayPolicyException ex) {
            throw ex;
        } catch (Exception ex) {
            throw unavailable();
        }
    }

    private GatewayPolicyException unavailable() {
        return new GatewayPolicyException(HttpStatus.SERVICE_UNAVAILABLE,
                "Idempotency service is temporarily unavailable", "POLICY_UNAVAILABLE");
    }

    private String sha256Hex(byte[] input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input);
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 not available", ex);
        }
    }

    public static class AcquireResult {
        private final boolean acquired;
        private final String ownerToken;
        private final IdempotencyRecord replayRecord;

        private AcquireResult(boolean acquired, String ownerToken, IdempotencyRecord replayRecord) {
            this.acquired = acquired;
            this.ownerToken = ownerToken;
            this.replayRecord = replayRecord;
        }

        public static AcquireResult acquired(String ownerToken) {
            return new AcquireResult(true, ownerToken, null);
        }

        public static AcquireResult replay(IdempotencyRecord replayRecord) {
            return new AcquireResult(false, null, replayRecord);
        }

        public boolean isAcquired() {
            return acquired;
        }

        public String getOwnerToken() {
            return ownerToken;
        }

        public IdempotencyRecord getReplayRecord() {
            return replayRecord;
        }
    }
}
