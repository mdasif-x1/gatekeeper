package in.coder.gatekeeper.management.controller;

import in.coder.gatekeeper.management.config.SecurityConfig;
import in.coder.gatekeeper.management.dto.responseDto.OrganizationResponse;
import in.coder.gatekeeper.management.dto.responseDto.TenantAdminResponse;
import in.coder.gatekeeper.management.entity.OrganizationStatus;
import in.coder.gatekeeper.management.service.OrganizationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(PlatformOrganizationController.class)
@Import(SecurityConfig.class)
class PlatformOrganizationControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private OrganizationService organizationService;

    @Test
    void findAll_withoutAuth_returnsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/platform/organizations"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void findAll_withTenantAdminRole_returnsForbidden() throws Exception {
        mockMvc.perform(get("/api/platform/organizations")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_TENANT_ADMIN"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void findAll_withPlatformAdminRole_returnsOk() throws Exception {
        when(organizationService.findAll()).thenReturn(List.of(
                new OrganizationResponse(1L, "FoodFast", "foodfast",
                        OrganizationStatus.ACTIVE, LocalDateTime.now(), LocalDateTime.now())
        ));

        mockMvc.perform(get("/api/platform/organizations")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_PLATFORM_ADMIN"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].slug").value("foodfast"));
    }

    @Test
    void getAndDeleteTenantAdmin_withPlatformAdminRole_succeeds() throws Exception {
        when(organizationService.getTenantAdmin(1L))
                .thenReturn(new TenantAdminResponse(10L, 1L, "foodfast-admin", true));

        mockMvc.perform(get("/api/platform/organizations/1/tenant-admin")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_PLATFORM_ADMIN"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("foodfast-admin"));

        mockMvc.perform(delete("/api/platform/organizations/1/tenant-admin")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_PLATFORM_ADMIN"))))
                .andExpect(status().isNoContent());

        verify(organizationService).deleteTenantAdmin(1L);
    }
}
