package in.coder.gatekeeper.gateway.service;

import in.coder.gatekeeper.gateway.dto.GatewayRoute;
import in.coder.gatekeeper.gateway.model.CompiledRoute;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class RouteRegistryTest {

    @Test
    void replaceAll_sortsBySpecificityAndMatches() {
        GatewayRoute general = new GatewayRoute();
        general.setRouteId("general");
        general.setPathPattern("/foodfast/**");

        GatewayRoute specific = new GatewayRoute();
        specific.setRouteId("orders");
        specific.setPathPattern("/foodfast/orders/**");

        RouteRegistry registry = new RouteRegistry();
        registry.replaceAll(List.of(general, specific));

        Optional<CompiledRoute> matched = registry.find("/foodfast/orders/123");
        assertTrue(matched.isPresent());
        assertEquals("orders", matched.get().getGatewayRoute().getRouteId());
        assertEquals("/foodfast/orders", matched.get().getSourcePathPrefix());

        assertTrue(registry.find("/unknown/path").isEmpty());
    }
}
