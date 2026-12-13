package in.coder.gatekeeper.gateway.service;

import com.sun.net.httpserver.HttpServer;
import in.coder.gatekeeper.gateway.config.SsrfDnsResolver;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class GatewaySsrfIntegrationTest {

    @Test
    void actualHttpClient5Transport_blocksProhibitedLoopbackBeforeConnection() throws Exception {
        AtomicBoolean backendHit = new AtomicBoolean(false);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/secret", exchange -> {
            backendHit.set(true);
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.start();

        try {
            CloseableHttpClient httpClient = HttpClients.custom()
                    .setConnectionManager(PoolingHttpClientConnectionManagerBuilder.create()
                            .setDnsResolver(new SsrfDnsResolver(false))
                            .build())
                    .disableRedirectHandling()
                    .build();
            RestClient restClient = RestClient.builder()
                    .requestFactory(new HttpComponentsClientHttpRequestFactory(httpClient))
                    .build();

            int port = server.getAddress().getPort();
            assertThrows(ResourceAccessException.class, () ->
                    restClient.get().uri("http://127.0.0.1:" + port + "/secret").retrieve().toBodilessEntity());
            assertFalse(backendHit.get());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void actualHttpClient5Transport_doesNotFollowRedirectsToInternalTargets() throws Exception {
        AtomicBoolean internalHit = new AtomicBoolean(false);
        HttpServer internalServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        internalServer.createContext("/internal", exchange -> {
            internalHit.set(true);
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        internalServer.start();

        HttpServer redirectServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        redirectServer.createContext("/start", exchange -> {
            exchange.getResponseHeaders().add("Location",
                    "http://127.0.0.1:" + internalServer.getAddress().getPort() + "/internal");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        redirectServer.start();

        try {
            CloseableHttpClient httpClient = HttpClients.custom()
                    .setConnectionManager(PoolingHttpClientConnectionManagerBuilder.create()
                            .setDnsResolver(new SsrfDnsResolver(true))
                            .build())
                    .disableRedirectHandling()
                    .build();
            RestClient restClient = RestClient.builder()
                    .requestFactory(new HttpComponentsClientHttpRequestFactory(httpClient))
                    .build();

            ResponseEntity<Void> response = restClient.get()
                    .uri("http://127.0.0.1:" + redirectServer.getAddress().getPort() + "/start")
                    .retrieve()
                    .toBodilessEntity();

            assertEquals(HttpStatus.FOUND, response.getStatusCode());
            assertFalse(internalHit.get());
        } finally {
            redirectServer.stop(0);
            internalServer.stop(0);
        }
    }
}
