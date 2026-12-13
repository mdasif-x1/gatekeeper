package in.coder.gatekeeper.gateway.service;

import in.coder.gatekeeper.gateway.exception.GatewayPolicyException;
import in.coder.gatekeeper.gateway.model.IdempotencyRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class IdempotencyServiceTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    private IdempotencyService service;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        service = new IdempotencyService(redisTemplate, objectMapper);
    }

    @Test
    void validateKey_missingBlankAndOverlength() {
        assertEquals(HttpStatus.BAD_REQUEST,
                assertThrows(GatewayPolicyException.class, () -> service.validateKey(null)).getStatus());
        assertEquals(HttpStatus.BAD_REQUEST,
                assertThrows(GatewayPolicyException.class, () -> service.validateKey("   ")).getStatus());
        assertEquals(HttpStatus.BAD_REQUEST,
                assertThrows(GatewayPolicyException.class, () -> service.validateKey("a".repeat(256))).getStatus());
        assertEquals("abc-123", service.validateKey("  abc-123  "));
    }

    @Test
    void keyHashingAndFingerprinting_areDeterministicAndSensitiveToChanges() {
        String k1 = service.buildRedisKey(1L, "orders", "key-1");
        String k2 = service.buildRedisKey(1L, "orders", "key-1");
        String k3 = service.buildRedisKey(2L, "orders", "key-1");
        assertEquals(k1, k2);
        assertNotEquals(k1, k3);
        assertTrue(k1.startsWith("gateway:idempotency:1:orders:"));

        String f1 = service.computeRequestFingerprint("POST", 1L, "orders", "/foodfast/orders", "a=1", "application/json", "{\"x\":1}".getBytes(StandardCharsets.UTF_8));
        String fDiffPath = service.computeRequestFingerprint("POST", 1L, "orders", "/foodfast/orders/2", "a=1", "application/json", "{\"x\":1}".getBytes(StandardCharsets.UTF_8));
        String fDiffQuery = service.computeRequestFingerprint("POST", 1L, "orders", "/foodfast/orders", "a=2", "application/json", "{\"x\":1}".getBytes(StandardCharsets.UTF_8));
        String fDiffBody = service.computeRequestFingerprint("POST", 1L, "orders", "/foodfast/orders", "a=1", "application/json", "{\"x\":2}".getBytes(StandardCharsets.UTF_8));
        String fEmpty = service.computeRequestFingerprint("POST", 1L, "orders", "/foodfast/orders", null, null, new byte[0]);

        assertNotEquals(f1, fDiffPath);
        assertNotEquals(f1, fDiffQuery);
        assertNotEquals(f1, fDiffBody);
        assertNotNull(fEmpty);
    }

    @Test
    void ttlCalculations_andCacheableStatuses() {
        assertEquals(30L, service.calculateProcessingTtlSeconds(1000));
        assertEquals(40L, service.calculateProcessingTtlSeconds(30000));
        assertEquals(86400L, IdempotencyService.COMPLETED_TTL_SECONDS);

        assertTrue(service.isCacheableStatus(200));
        assertTrue(service.isCacheableStatus(201));
        assertTrue(service.isCacheableStatus(400));
        assertFalse(service.isCacheableStatus(408));
        assertFalse(service.isCacheableStatus(425));
        assertFalse(service.isCacheableStatus(429));
        assertFalse(service.isCacheableStatus(500));
    }

    @Test
    void acquireOrInspect_firstAcquire_processing409_completedReplay_and422() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);

        // 1. First acquire
        when(valueOperations.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true);
        IdempotencyService.AcquireResult res = service.acquireOrInspect("k", "hash1", 30L);
        assertTrue(res.isAcquired());
        assertNotNull(res.getOwnerToken());

        // 2. PROCESSING -> 409
        when(valueOperations.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(false);
        String procJson = objectMapper.writeValueAsString(new IdempotencyRecord("PROCESSING", "tok", "hash1", 0, null, null));
        when(valueOperations.get("k")).thenReturn(procJson);
        assertEquals(HttpStatus.CONFLICT,
                assertThrows(GatewayPolicyException.class, () -> service.acquireOrInspect("k", "hash1", 30L)).getStatus());

        // 3. COMPLETED matching hash -> replay
        String compJson = objectMapper.writeValueAsString(new IdempotencyRecord(
                "COMPLETED", "tok", "hash1", 201, Map.of("X-Test", List.of("1")),
                Base64.getEncoder().encodeToString("ok".getBytes(StandardCharsets.UTF_8))));
        when(valueOperations.get("k")).thenReturn(compJson);
        IdempotencyService.AcquireResult replay = service.acquireOrInspect("k", "hash1", 30L);
        assertFalse(replay.isAcquired());
        assertEquals(201, replay.getReplayRecord().getStatusCode());

        // 4. COMPLETED different hash -> 422
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY,
                assertThrows(GatewayPolicyException.class, () -> service.acquireOrInspect("k", "hash2", 30L)).getStatus());

        // 5. Malformed JSON -> 503
        when(valueOperations.get("k")).thenReturn("{bad-json");
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE,
                assertThrows(GatewayPolicyException.class, () -> service.acquireOrInspect("k", "hash1", 30L)).getStatus());
    }

    @Test
    void completeAndRelease_invokeAtomicScripts() {
        when(redisTemplate.execute(any(RedisScript.class), anyList(), any(), any(), any())).thenReturn(1L);
        service.complete("k", "owner-1", "hash1", 200, Map.of(), "ok".getBytes(StandardCharsets.UTF_8));
        verify(redisTemplate).execute(any(RedisScript.class), eq(List.of("k")), eq("owner-1"), anyString(), eq("86400"));

        when(redisTemplate.execute(any(RedisScript.class), anyList(), any())).thenReturn(1L);
        service.release("k", "owner-1");
        verify(redisTemplate).execute(any(RedisScript.class), eq(List.of("k")), eq("owner-1"));
    }
}
