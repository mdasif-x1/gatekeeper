package in.coder.gatekeeper.gateway.service;

import com.sun.net.httpserver.HttpServer;
import in.coder.gatekeeper.gateway.dto.GatewayAccessEvent;
import in.coder.gatekeeper.gateway.dto.GatewayRoute;
import in.coder.gatekeeper.gateway.dto.HeaderRule;
import in.coder.gatekeeper.gateway.event.AccessEventPublisher;
import in.coder.gatekeeper.gateway.exception.GatewayPolicyException;
import in.coder.gatekeeper.gateway.model.IdempotencyRecord;
import in.coder.gatekeeper.gateway.model.RateLimitResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GatewayServiceTest {

    @Mock
    private RateLimitService rateLimitService;

    @Mock
    private IdempotencyService idempotencyService;

    @Mock
    private AccessEventPublisher accessEventPublisher;

    private HttpServer backendServer;
    private int backendPort;
    private GatewayService service;
    private RouteRegistry registry;

    @BeforeEach
    void setUp() throws IOException {
        backendServer = HttpServer.create(new InetSocketAddress(0), 0);
        backendPort = backendServer.getAddress().getPort();
        backendServer.createContext("/api/orders", exchange -> {
            String path = exchange.getRequestURI().toString();
            if (path.contains("/slow")) {
                try {
                    Thread.sleep(500);
                } catch (InterruptedException ignored) {
                }
            }
            int status = path.contains("/not-found") ? 404 : (path.contains("/err") ? 500 : 200);
            String reqHdr = exchange.getRequestHeaders().getFirst("X-Gateway-Added");
            String removedHdr = exchange.getRequestHeaders().getFirst("X-Secret");
            String body = "path=" + path + "|added=" + reqHdr + "|secret=" + removedHdr;
            exchange.getResponseHeaders().add("X-Backend-Header", "val1");
            exchange.getResponseHeaders().add("X-Backend-Header", "val2");
            exchange.getResponseHeaders().add("X-To-Remove", "secret");
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        backendServer.start();

        registry = new RouteRegistry();
        service = new GatewayService(registry, new ObjectMapper(), rateLimitService, idempotencyService, accessEventPublisher);
    }

    @AfterEach
    void tearDown() {
        backendServer.stop(0);
    }

    private GatewayRoute baseRoute(int timeoutMs) {
        GatewayRoute route = new GatewayRoute();
        route.setOrganizationId(1L);
        route.setRouteId("orders");
        route.setPathPattern("/foodfast/orders/**");
        route.setTargetBaseUrl("http://localhost:" + backendPort);
        route.setTargetPathPrefix("/api/orders");
        route.setAllowedMethods(Set.of("GET", "POST"));
        route.setRequestsPerMinute(10);
        route.setResponseTimeoutMs(timeoutMs);
        route.setHeaderRules(List.of(
                rule("REQUEST", "ADD", "X-Gateway-Added", "true"),
                rule("REQUEST", "REMOVE", "X-Secret", null),
                rule("RESPONSE", "ADD", "X-Served-By", "GateKeeper"),
                rule("RESPONSE", "REMOVE", "X-To-Remove", null)
        ));
        return route;
    }

    private HeaderRule rule(String dir, String action, String name, String val) {
        HeaderRule r = new HeaderRule();
        r.setDirection(dir);
        r.setAction(action);
        r.setHeaderName(name);
        r.setHeaderValue(val);
        return r;
    }

    @Test
    void handle_404_405_429_stillWork() {
        GatewayRoute route = baseRoute(2000);
        route.setAllowedMethods(Set.of("GET"));
        registry.replaceAll(List.of(route));

        assertEquals(HttpStatus.NOT_FOUND,
                service.handle(new MockHttpServletRequest("GET", "/unknown")).getStatusCode());

        MockHttpServletRequest methodReq = new MockHttpServletRequest("POST", "/foodfast/orders/1");
        methodReq.addHeader("X-Correlation-ID", "corr-123");
        ResponseEntity<byte[]> methodRes = service.handle(methodReq);
        assertEquals(HttpStatus.METHOD_NOT_ALLOWED, methodRes.getStatusCode());
        assertEquals("corr-123", methodRes.getHeaders().getFirst("X-Correlation-ID"));
        assertTrue(methodRes.getHeaders().getFirst(HttpHeaders.ALLOW).contains("GET"));

        when(rateLimitService.check(any(), anyString()))
                .thenReturn(new RateLimitResult(false, 10, 0, 30));
        ResponseEntity<byte[]> rateRes = service.handle(new MockHttpServletRequest("GET", "/foodfast/orders/1"));
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, rateRes.getStatusCode());
        assertEquals("30", rateRes.getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
    }

    @Test
    void handle_forwardsWithPathRewriteHeadersAndPreserves4xx5xx() {
        registry.replaceAll(List.of(baseRoute(2000)));
        when(rateLimitService.check(any(), anyString()))
                .thenReturn(new RateLimitResult(true, 10, 9, 60));

        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/foodfast/orders/123");
        req.setQueryString("a=1&a=2");
        req.addHeader("X-Secret", "top-secret");
        req.addHeader("X-Correlation-ID", "corr-999");

        ResponseEntity<byte[]> res = service.handle(req);
        assertEquals(HttpStatus.OK, res.getStatusCode());
        String body = new String(res.getBody(), StandardCharsets.UTF_8);
        assertTrue(body.contains("path=/api/orders/123?a=1&a=2"));
        assertTrue(body.contains("added=true"));
        assertTrue(body.contains("secret=null"));
        assertEquals("GateKeeper", res.getHeaders().getFirst("X-Served-By"));
        assertNull(res.getHeaders().getFirst("X-To-Remove"));
        assertEquals(List.of("val1", "val2"), res.getHeaders().get("X-Backend-Header"));
        assertEquals("corr-999", res.getHeaders().getFirst("X-Correlation-ID"));
        assertEquals("10", res.getHeaders().getFirst("X-RateLimit-Limit"));
        assertEquals("9", res.getHeaders().getFirst("X-RateLimit-Remaining"));

        // 4xx and 5xx pass-through
        assertEquals(HttpStatus.NOT_FOUND,
                service.handle(new MockHttpServletRequest("GET", "/foodfast/orders/not-found")).getStatusCode());
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR,
                service.handle(new MockHttpServletRequest("GET", "/foodfast/orders/err")).getStatusCode());
    }

    @Test
    void handle_timeoutReturns504_andUnreachableReturns502() {
        when(rateLimitService.check(any(), anyString()))
                .thenReturn(new RateLimitResult(true, 10, 9, 60));

        // 504 timeout
        registry.replaceAll(List.of(baseRoute(100)));
        ResponseEntity<byte[]> timeoutRes = service.handle(new MockHttpServletRequest("GET", "/foodfast/orders/slow"));
        assertEquals(HttpStatus.GATEWAY_TIMEOUT, timeoutRes.getStatusCode());

        // 502 unreachable
        GatewayRoute deadRoute = baseRoute(1000);
        deadRoute.setTargetBaseUrl("http://localhost:1");
        registry.replaceAll(List.of(deadRoute));
        ResponseEntity<byte[]> badGwRes = service.handle(new MockHttpServletRequest("GET", "/foodfast/orders/1"));
        assertEquals(HttpStatus.BAD_GATEWAY, badGwRes.getStatusCode());
    }

    @Test
    void handle_idempotentPost_missingKey400_firstForward_andReplay() {
        GatewayRoute route = baseRoute(2000);
        route.setIdempotencyEnabled(true);
        registry.replaceAll(List.of(route));
        when(rateLimitService.check(any(), anyString()))
                .thenReturn(new RateLimitResult(true, 10, 9, 60));

        // Missing key -> 400
        when(idempotencyService.validateKey(null))
                .thenThrow(new GatewayPolicyException(HttpStatus.BAD_REQUEST, "Idempotency-Key header is required", "IDEMPOTENCY_KEY_MISSING"));
        MockHttpServletRequest missingReq = new MockHttpServletRequest("POST", "/foodfast/orders/1");
        assertEquals(HttpStatus.BAD_REQUEST, service.handle(missingReq).getStatusCode());

        // Replay -> returns stored response without calling backend
        when(idempotencyService.validateKey("key-1")).thenReturn("key-1");
        when(idempotencyService.buildRedisKey(1L, "orders", "key-1")).thenReturn("rk");
        when(idempotencyService.computeRequestFingerprint(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn("fp");
        when(idempotencyService.calculateProcessingTtlSeconds(2000)).thenReturn(30L);
        IdempotencyRecord replayRecord = new IdempotencyRecord(
                "COMPLETED", "tok", "fp", 201,
                java.util.Map.of("X-Served-By", List.of("GateKeeper")),
                java.util.Base64.getEncoder().encodeToString("replayed".getBytes(StandardCharsets.UTF_8)));
        when(idempotencyService.acquireOrInspect("rk", "fp", 30L))
                .thenReturn(IdempotencyService.AcquireResult.replay(replayRecord));

        MockHttpServletRequest replayReq = new MockHttpServletRequest("POST", "/foodfast/orders/1");
        replayReq.addHeader("Idempotency-Key", "key-1");
        replayReq.addHeader("X-Correlation-ID", "corr-replay");
        ResponseEntity<byte[]> replayRes = service.handle(replayReq);
        assertEquals(HttpStatus.CREATED, replayRes.getStatusCode());
        assertEquals("replayed", new String(replayRes.getBody(), StandardCharsets.UTF_8));
        assertEquals("corr-replay", replayRes.getHeaders().getFirst("X-Correlation-ID"));

        ArgumentCaptor<GatewayAccessEvent> captor = ArgumentCaptor.forClass(GatewayAccessEvent.class);
        org.mockito.Mockito.verify(accessEventPublisher, org.mockito.Mockito.times(2)).publish(captor.capture());
        List<GatewayAccessEvent> events = captor.getAllValues();
        assertEquals("IDEMPOTENCY_KEY_MISSING", events.get(0).getOutcome());
        assertEquals(400, events.get(0).getStatusCode());
        assertFalse(events.get(0).isIdempotentReplay());

        assertEquals("REPLAYED", events.get(1).getOutcome());
        assertEquals(201, events.get(1).getStatusCode());
        assertTrue(events.get(1).isIdempotentReplay());
        assertEquals(1L, events.get(1).getOrganizationId());
        assertEquals("orders", events.get(1).getRouteId());
        assertNotNull(events.get(1).getEventId());
        assertTrue(events.get(1).getDurationMs() >= 0);
    }
}
