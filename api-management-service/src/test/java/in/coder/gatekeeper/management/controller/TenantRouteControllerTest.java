package in.coder.gatekeeper.management.controller;

import in.coder.gatekeeper.management.config.SecurityConfig;
import in.coder.gatekeeper.management.dto.responseDto.RouteResponse;
import in.coder.gatekeeper.management.service.RouteService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({TenantRouteController.class, GatewayConfigurationController.class})
@Import(SecurityConfig.class)
class TenantRouteControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private RouteService routeService;

    @Test
    void staticUi_isPermittedWithoutAuth() throws Exception {
        mockMvc.perform(get("/index.html"))
                .andExpect(status().isOk());
    }

    @Test
    void tenantRoutes_requiresTenantAdminRole() throws Exception {
        mockMvc.perform(get("/api/tenant/routes"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/tenant/routes")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_PLATFORM_ADMIN"))))
                .andExpect(status().isForbidden());

        when(routeService.findAllForTenant()).thenReturn(List.of());
        mockMvc.perform(get("/api/tenant/routes")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_TENANT_ADMIN"))))
                .andExpect(status().isOk());
    }

    @Test
    void gatewayRoutes_requiresGatewayServiceRole() throws Exception {
        mockMvc.perform(get("/api/gateway/routes")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_TENANT_ADMIN"))))
                .andExpect(status().isForbidden());

        when(routeService.findAllActiveForGateway()).thenReturn(List.<RouteResponse>of());
        mockMvc.perform(get("/api/gateway/routes")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_GATEWAY_SERVICE"))))
                .andExpect(status().isOk());
    }
}
