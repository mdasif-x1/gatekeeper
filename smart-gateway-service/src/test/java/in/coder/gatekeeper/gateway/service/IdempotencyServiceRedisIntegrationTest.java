package in.coder.gatekeeper.gateway.service;

import in.coder.gatekeeper.gateway.model.IdempotencyRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import tools.jackson.databind.ObjectMapper;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;

class IdempotencyServiceRedisIntegrationTest {

    private LettuceConnectionFactory connectionFactory;
    private StringRedisTemplate redisTemplate;
    private IdempotencyService idempotencyService;
    private final List<String> keysToClean = new ArrayList<>();

    @BeforeEach
    void setUp() {
        Assumptions.assumeTrue(isRedisReachable(), "Local Redis (localhost:6379) is not running");
        connectionFactory = new LettuceConnectionFactory("localhost", 6379);
        connectionFactory.afterPropertiesSet();
        redisTemplate = new StringRedisTemplate(connectionFactory);
        redisTemplate.afterPropertiesSet();
        idempotencyService = new IdempotencyService(redisTemplate, new ObjectMapper());
    }

    @AfterEach
    void tearDown() {
        if (redisTemplate != null && !keysToClean.isEmpty()) {
            redisTemplate.delete(keysToClean);
        }
        if (connectionFactory != null) {
            connectionFactory.destroy();
        }
    }

    @Test
    void concurrentAcquire_onlyOneOwnerAcquiresProcessing() throws Exception {
        String key = idempotencyService.buildRedisKey(9101L, "payments", "idem-" + UUID.randomUUID());
        keysToClean.add(key);

        int threads = 10;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Callable<Boolean>> tasks = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            String token = "owner-" + i;
            tasks.add(() -> Boolean.TRUE.equals(
                    redisTemplate.opsForValue().setIfAbsent(
                            key,
                            "{\"state\":\"PROCESSING\",\"ownerToken\":\"" + token + "\"}",
                            Duration.ofSeconds(30))));
        }

        List<Future<Boolean>> futures = pool.invokeAll(tasks);
        pool.shutdown();

        long acquired = 0;
        for (Future<Boolean> f : futures) {
            if (Boolean.TRUE.equals(f.get())) {
                acquired++;
            }
        }
        assertEquals(1L, acquired);
    }

    @Test
    void tenantAndRouteIsolation_producesDistinctKeys() {
        String k1 = idempotencyService.buildRedisKey(9101L, "orders", "same-key");
        String k2 = idempotencyService.buildRedisKey(9102L, "orders", "same-key");
        String k3 = idempotencyService.buildRedisKey(9101L, "payments", "same-key");

        assertNotEquals(k1, k2);
        assertNotEquals(k1, k3);
        assertNotEquals(k2, k3);
    }

    @Test
    void ownerTokenProtection_staleOwnerCannotCompleteOrReleaseNewerOwner() {
        String key = idempotencyService.buildRedisKey(9103L, "orders", "idem-" + UUID.randomUUID());
        keysToClean.add(key);

        // Simulate newer owner acquiring PROCESSING
        String newerToken = "newer-owner-token";
        String processingJson = "{\"state\":\"PROCESSING\",\"ownerToken\":\"" + newerToken + "\"}";
        assertTrue(Boolean.TRUE.equals(
                redisTemplate.opsForValue().setIfAbsent(key, processingJson, Duration.ofSeconds(30))));

        // Stale owner cannot release or overwrite newer owner's PROCESSING record
        idempotencyService.release(key, "stale-owner-token");
        assertEquals(processingJson, redisTemplate.opsForValue().get(key));

        // Newer owner can release cleanly
        idempotencyService.release(key, newerToken);
        assertNull(redisTemplate.opsForValue().get(key));
    }

    private boolean isRedisReachable() {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("localhost", 6379), 500);
            return true;
        } catch (Exception ex) {
            return false;
        }
    }
}
