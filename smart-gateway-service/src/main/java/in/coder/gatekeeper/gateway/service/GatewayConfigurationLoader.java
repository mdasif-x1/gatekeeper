package in.coder.gatekeeper.gateway.service;

import in.coder.gatekeeper.gateway.client.ManagementApiClient;
import in.coder.gatekeeper.gateway.dto.GatewayRoute;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;

@Component
public class GatewayConfigurationLoader implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(GatewayConfigurationLoader.class);
    private static final int MAX_STARTUP_ATTEMPTS = 3;
    private static final long BASE_BACKOFF_MS = 1000L;

    private final ManagementApiClient managementApiClient;
    private final RouteRegistry routeRegistry;
    private final ReentrantLock refreshLock = new ReentrantLock();
    private final AtomicBoolean routesLoaded = new AtomicBoolean(false);

    public GatewayConfigurationLoader(ManagementApiClient managementApiClient,
                                      RouteRegistry routeRegistry) {
        this.managementApiClient = managementApiClient;
        this.routeRegistry = routeRegistry;
    }

    @Override
    public void run(ApplicationArguments arguments) {
        for (int attempt = 1; attempt <= MAX_STARTUP_ATTEMPTS; attempt++) {
            try {
                refresh();
                return;
            } catch (Exception ex) {
                log.warn("Initial route load attempt {}/{} failed: {}",
                        attempt, MAX_STARTUP_ATTEMPTS, ex.getMessage());
                if (attempt < MAX_STARTUP_ATTEMPTS) {
                    long jitter = ThreadLocalRandom.current().nextLong(100, 400);
                    long delay = BASE_BACKOFF_MS * (1L << (attempt - 1)) + jitter;
                    try {
                        Thread.sleep(delay);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
        }
        log.error("Gateway started in degraded state: initial route load failed after {} attempts; " +
                "periodic reconciliation will retry", MAX_STARTUP_ATTEMPTS);
    }

    @Scheduled(fixedDelayString = "${gateway.configuration.reconcile-interval-ms:60000}",
               initialDelayString = "${gateway.configuration.reconcile-interval-ms:60000}")
    public void reconcile() {
        try {
            refresh();
        } catch (Exception ex) {
            log.warn("Periodic route reconciliation failed: {}", ex.getMessage());
        }
    }

    public void refresh() {
        if (!refreshLock.tryLock()) {
            log.debug("Skipping overlapping route refresh");
            return;
        }
        try {
            List<GatewayRoute> routes = managementApiClient.fetchActiveRoutes();
            routeRegistry.replaceAll(routes);
            routesLoaded.set(true);
        } finally {
            refreshLock.unlock();
        }
    }

    public boolean isRoutesLoaded() {
        return routesLoaded.get();
    }
}
