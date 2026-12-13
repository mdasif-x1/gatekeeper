package in.coder.gatekeeper.gateway.service;

import in.coder.gatekeeper.gateway.client.ManagementApiClient;
import in.coder.gatekeeper.gateway.dto.GatewayRoute;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.DefaultApplicationArguments;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GatewayConfigurationLoaderTest {

    @Mock
    private ManagementApiClient managementApiClient;

    @Mock
    private RouteRegistry routeRegistry;

    @Test
    void run_andRefresh_fetchActiveRoutesAndUpdateRegistry() {
        GatewayRoute route = new GatewayRoute();
        route.setTargetPathPrefix("/api/orders");
        List<GatewayRoute> routes = List.of(route);
        when(managementApiClient.fetchActiveRoutes()).thenReturn(routes);

        GatewayConfigurationLoader loader = new GatewayConfigurationLoader(managementApiClient, routeRegistry);
        loader.run(new DefaultApplicationArguments());

        verify(managementApiClient).fetchActiveRoutes();
        verify(routeRegistry).replaceAll(routes);
        assertTrue(loader.isRoutesLoaded());
    }

    @Test
    void run_retriesAndStartsDegradedWhenManagementUnavailable_thenRecoversOnReconcile() {
        GatewayRoute route = new GatewayRoute();
        route.setTargetPathPrefix("/api/orders");
        List<GatewayRoute> routes = List.of(route);

        when(managementApiClient.fetchActiveRoutes())
                .thenThrow(new RuntimeException("Management down"))
                .thenThrow(new RuntimeException("Management down"))
                .thenThrow(new RuntimeException("Management down"))
                .thenReturn(routes);

        GatewayConfigurationLoader loader = new GatewayConfigurationLoader(managementApiClient, routeRegistry);
        loader.run(new DefaultApplicationArguments());

        assertFalse(loader.isRoutesLoaded());
        verify(managementApiClient, times(3)).fetchActiveRoutes();
        verifyNoInteractions(routeRegistry);

        loader.reconcile();

        assertTrue(loader.isRoutesLoaded());
        verify(routeRegistry).replaceAll(routes);
    }

    @Test
    void reconcile_whenManagementFails_preservesLastKnownGoodRoutes_thenUpdatesOnNextSuccess() {
        GatewayRoute route = new GatewayRoute();
        route.setTargetPathPrefix("/api/orders");
        List<GatewayRoute> routes = List.of(route);

        when(managementApiClient.fetchActiveRoutes())
                .thenReturn(routes)
                .thenThrow(new RuntimeException("Temporary outage"))
                .thenReturn(routes);

        GatewayConfigurationLoader loader = new GatewayConfigurationLoader(managementApiClient, routeRegistry);
        loader.run(new DefaultApplicationArguments());
        loader.reconcile();
        loader.reconcile();

        verify(routeRegistry, times(2)).replaceAll(routes);
    }
}
