package in.coder.gatekeeper.gateway.service;

import in.coder.gatekeeper.gateway.dto.GatewayRoute;
import in.coder.gatekeeper.gateway.exception.GatewayPolicyException;
import in.coder.gatekeeper.gateway.model.RateLimitResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.HttpStatus;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RateLimitServiceTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Test
    void check_allowedAndExceededAndRedisFailure() {
        RateLimitService service = new RateLimitService(redisTemplate);

        GatewayRoute route = new GatewayRoute();
        route.setOrganizationId(1L);
        route.setRouteId("orders");
        route.setRequestsPerMinute(2);

        when(redisTemplate.execute(any(RedisScript.class), anyList(), any(), any(), any(), any()))
                .thenReturn("1:1:0")
                .thenReturn("0:0:45")
                .thenThrow(new RuntimeException("Redis down"));

        RateLimitResult allowed = service.check(route, "127.0.0.1");
        assertTrue(allowed.isAllowed());
        assertEquals(1L, allowed.getRemaining());

        RateLimitResult exceeded = service.check(route, "127.0.0.1");
        assertFalse(exceeded.isAllowed());
        assertEquals(45L, exceeded.getRetryAfterSeconds());

        GatewayPolicyException ex = assertThrows(GatewayPolicyException.class,
                () -> service.check(route, "127.0.0.1"));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatus());
    }
}
