package in.coder.gatekeeper.analytics.controller;

import in.coder.gatekeeper.analytics.config.Security;
import in.coder.gatekeeper.analytics.dto.responseDto.AnalyticsSummaryResponse;
import in.coder.gatekeeper.analytics.service.AnalyticsService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AnalyticsController.class)
@Import(Security.class)
class AnalyticsControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AnalyticsService analyticsService;

    @Test
    void summary_withoutAuth_returnsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/analytics/summary"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void summary_withGatewayRole_returnsForbidden() throws Exception {
        mockMvc.perform(get("/api/analytics/summary")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_GATEWAY_SERVICE"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void summary_withTenantAdmin_returnsOk() throws Exception {
        when(analyticsService.getSummary(any(), any(), any(), any()))
                .thenReturn(new AnalyticsSummaryResponse(1L, null, null, 5L, 4L, 1L, 0L, 0L, 12.0, Map.of(200, 4L), Map.of("orders", 5L)));

        mockMvc.perform(get("/api/analytics/summary")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_TENANT_ADMIN"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalRequests").value(5));
    }
}
