package in.coder.gatekeeper.gateway.client;

import com.sun.net.httpserver.HttpServer;
import in.coder.gatekeeper.gateway.dto.GatewayRoute;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ManagementApiClientTest {

    private HttpServer server;
    private ManagementApiClient client;
    private final AtomicInteger loginCount = new AtomicInteger();
    private final AtomicInteger routesCount = new AtomicInteger();
    private volatile boolean force401Once = false;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/api/auth/login", exchange -> {
            int count = loginCount.incrementAndGet();
            String token = "jwt-token-" + count;
            String body = "{\"token\":\"" + token + "\",\"tokenType\":\"Bearer\",\"expiresInSeconds\":3600,\"role\":\"GATEWAY_SERVICE\"}";
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.createContext("/api/gateway/routes", exchange -> {
            routesCount.incrementAndGet();
            String auth = exchange.getRequestHeaders().getFirst("Authorization");
            if (force401Once) {
                force401Once = false;
                exchange.sendResponseHeaders(401, -1);
                exchange.close();
                return;
            }
            assertNotNull(auth);
            assertTrue(auth.startsWith("Bearer jwt-token-"));
            String body = "[{\"id\":1,\"organizationId\":1,\"organizationSlug\":\"foodfast\",\"routeId\":\"orders\",\"name\":\"Orders\",\"pathPattern\":\"/foodfast/orders/**\",\"targetBaseUrl\":\"http://localhost:9001\",\"targetPathPrefix\":\"/api/orders\",\"allowedMethods\":[\"GET\"],\"requestsPerMinute\":60,\"responseTimeoutMs\":2000,\"idempotencyEnabled\":true,\"active\":true,\"configurationVersion\":1,\"headerRules\":[]}]";
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();
        String baseUrl = "http://localhost:" + server.getAddress().getPort();
        client = new ManagementApiClient(baseUrl, "gateway-service", "gateway123");
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    @Test
    void fetchActiveRoutes_cachesTokenAndRefreshesOn401() {
        List<GatewayRoute> first = client.fetchActiveRoutes();
        assertEquals(1, first.size());
        assertEquals("orders", first.get(0).getRouteId());
        assertEquals(1, loginCount.get());

        // Second call reuses cached JWT
        List<GatewayRoute> second = client.fetchActiveRoutes();
        assertEquals(1, second.size());
        assertEquals(1, loginCount.get());

        // Force 401 on next route fetch -> should re-authenticate and retry
        force401Once = true;
        List<GatewayRoute> third = client.fetchActiveRoutes();
        assertEquals(1, third.size());
        assertEquals(2, loginCount.get());
        assertEquals(4, routesCount.get());
    }
}
