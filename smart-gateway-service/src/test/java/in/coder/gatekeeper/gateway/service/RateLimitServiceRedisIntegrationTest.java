package in.coder.gatekeeper.gateway.service;

import in.coder.gatekeeper.gateway.dto.GatewayRoute;
import in.coder.gatekeeper.gateway.model.RateLimitResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.net.InetSocketAddress;
import java.net.Socket;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;

class RateLimitServiceRedisIntegrationTest {

    private LettuceConnectionFactory connectionFactory;
    private StringRedisTemplate redisTemplate;
    private RateLimitService rateLimitService;
    private final List<String> keysToClean = new ArrayList<>();

    @BeforeEach
    void setUp() {
        Assumptions.assumeTrue(isRedisReachable(), "Local Redis (localhost:6379) is not running");
        connectionFactory = new LettuceConnectionFactory("localhost", 6379);
        connectionFactory.afterPropertiesSet();
        redisTemplate = new StringRedisTemplate(connectionFactory);
        redisTemplate.afterPropertiesSet();
        rateLimitService = new RateLimitService(redisTemplate);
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

    private boolean isRedisReachable() {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("localhost", 6379), 500);
            return true;
        } catch (Exception ex) {
            return false;
        }
    }

    @Test
    void slidingWindow_enforcesLimitAndIsolatesTenantsAndRoutes() {
        GatewayRoute routeA = route(9001L, "orders", 2);
        GatewayRoute routeB = route(9002L, "orders", 2);
        keysToClean.add("gateway:rate:9001:orders:10.0.0.1");
        keysToClean.add("gateway:rate:9002:orders:10.0.0.1");
        keysToClean.add("gateway:rate:9001:orders:10.0.0.2");

        assertTrue(rateLimitService.check(routeA, "10.0.0.1").isAllowed());
        assertTrue(rateLimitService.check(routeA, "10.0.0.1").isAllowed());
        RateLimitResult third = rateLimitService.check(routeA, "10.0.0.1");
        assertFalse(third.isAllowed());
        assertEquals(0L, third.getRemaining());
        assertTrue(third.getRetryAfterSeconds() >= 1L);

        // Different tenant and different client IP remain unaffected
        assertTrue(rateLimitService.check(routeB, "10.0.0.1").isAllowed());
        assertTrue(rateLimitService.check(routeA, "10.0.0.2").isAllowed());
    }

    @Test
    void slidingWindow_concurrentRequestsNeverExceedLimit() throws Exception {
        GatewayRoute route = route(9003L, "concurrent", 5);
        keysToClean.add("gateway:rate:9003:concurrent:10.0.0.9");

        int totalRequests = 12;
        ExecutorService pool = Executors.newFixedThreadPool(totalRequests);
        List<Callable<Boolean>> tasks = new ArrayList<>();
        for (int i = 0; i < totalRequests; i++) {
            tasks.add(() -> rateLimitService.check(route, "10.0.0.9").isAllowed());
        }

        List<Future<Boolean>> futures = pool.invokeAll(tasks);
        pool.shutdown();

        long allowedCount = 0;
        for (Future<Boolean> f : futures) {
            if (Boolean.TRUE.equals(f.get())) {
                allowedCount++;
            }
        }
        assertEquals(5L, allowedCount);
    }

    private GatewayRoute route(Long orgId, String routeId, int rpm) {
        GatewayRoute r = new GatewayRoute();
        r.setOrganizationId(orgId);
        r.setRouteId(routeId);
        r.setRequestsPerMinute(rpm);
        return r;
    }
}
