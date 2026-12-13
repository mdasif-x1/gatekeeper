package in.coder.gatekeeper.management.service;

import in.coder.gatekeeper.management.dto.requestDto.HeaderRuleRequest;
import in.coder.gatekeeper.management.dto.requestDto.RouteRequest;
import in.coder.gatekeeper.management.dto.requestDto.RouteStatusRequest;
import in.coder.gatekeeper.management.dto.responseDto.RouteResponse;
import in.coder.gatekeeper.management.entity.ApiRoute;
import in.coder.gatekeeper.management.entity.Organization;
import in.coder.gatekeeper.management.entity.OrganizationStatus;
import in.coder.gatekeeper.management.entity.RouteConfigurationVersion;
import in.coder.gatekeeper.management.event.GatewayConfigurationEventService;
import in.coder.gatekeeper.management.exception.ApiException;
import in.coder.gatekeeper.management.repository.ApiRouteRepository;
import in.coder.gatekeeper.management.repository.ControlPlaneAuditRecordRepository;
import in.coder.gatekeeper.management.repository.RouteConfigurationVersionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RouteServiceTest {

    @Mock
    private ApiRouteRepository apiRouteRepository;

    @Mock
    private RouteConfigurationVersionRepository versionRepository;

    @Mock
    private ControlPlaneAuditRecordRepository auditRecordRepository;

    @Mock
    private TenantContext tenantContext;

    @Mock
    private AuditService auditService;

    @Mock
    private GatewayConfigurationEventService eventService;

    private RouteService routeService;

    private Organization activeOrg;

    @BeforeEach
    void setUp() {
        routeService = new RouteService(
                apiRouteRepository,
                versionRepository,
                auditRecordRepository,
                tenantContext,
                auditService,
                new ObjectMapper(),
                eventService
        );
        activeOrg = new Organization();
        activeOrg.setId(1L);
        activeOrg.setName("FoodFast");
        activeOrg.setSlug("foodfast");
        activeOrg.setStatus(OrganizationStatus.ACTIVE);
    }

    private RouteRequest validRequest() {
        RouteRequest req = new RouteRequest();
        req.setRouteId("orders");
        req.setName("Orders API");
        req.setPathPattern("/foodfast/orders/**");
        req.setTargetBaseUrl("http://localhost:9001");
        req.setTargetPathPrefix("/api/orders");
        req.setAllowedMethods(Set.of("get", "POST"));
        req.setRequestsPerMinute(60);
        req.setResponseTimeoutMs(2000);
        req.setIdempotencyEnabled(true);
        req.setActive(true);
        return req;
    }

    @Test
    void createRoute_valid_persistsVersionAndAudit() {
        when(tenantContext.getOrganization()).thenReturn(activeOrg);
        when(apiRouteRepository.existsByOrganizationIdAndRouteId(1L, "orders")).thenReturn(false);
        when(apiRouteRepository.save(any(ApiRoute.class))).thenAnswer(inv -> {
            ApiRoute r = inv.getArgument(0);
            r.setId(10L);
            return r;
        });

        RouteResponse response = routeService.create(validRequest());

        assertEquals("orders", response.getRouteId());
        assertEquals(1L, response.getConfigurationVersion());
        verify(versionRepository).save(any(RouteConfigurationVersion.class));
        verify(auditService).record(eq(activeOrg), eq("CREATE_ROUTE"), eq("API_ROUTE"), eq("orders"), anyLong(), anyString());
        verify(eventService).publish("ROUTE_CREATED", 1L, "orders", 1L);
    }

    @Test
    void createRoute_invalidPathPrefix_throwsBadRequest() {
        when(tenantContext.getOrganization()).thenReturn(activeOrg);
        RouteRequest req = validRequest();
        req.setPathPattern("/other-tenant/orders/**");

        ApiException ex = assertThrows(ApiException.class, () -> routeService.create(req));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatus());
    }

    @Test
    void createRoute_invalidTargetUrl_throwsBadRequest() {
        when(tenantContext.getOrganization()).thenReturn(activeOrg);
        RouteRequest req = validRequest();
        req.setTargetBaseUrl("ftp://localhost:9001");

        ApiException ex = assertThrows(ApiException.class, () -> routeService.create(req));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatus());
    }

    @Test
    void createRoute_headerAddWithoutValue_throwsBadRequest() {
        when(tenantContext.getOrganization()).thenReturn(activeOrg);
        RouteRequest req = validRequest();
        HeaderRuleRequest rule = new HeaderRuleRequest();
        rule.setDirection("REQUEST");
        rule.setAction("ADD");
        rule.setHeaderName("X-Gateway");
        rule.setHeaderValue("   ");
        req.setHeaderRules(List.of(rule));

        ApiException ex = assertThrows(ApiException.class, () -> routeService.create(req));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatus());
    }

    @Test
    void crossTenantAccess_findUpdateStatusDelete_throwsNotFound() {
        when(tenantContext.getOrganization()).thenReturn(activeOrg);
        when(apiRouteRepository.findByIdAndOrganizationId(99L, 1L)).thenReturn(Optional.empty());

        assertEquals(HttpStatus.NOT_FOUND,
                assertThrows(ApiException.class, () -> routeService.findById(99L)).getStatus());
        assertEquals(HttpStatus.NOT_FOUND,
                assertThrows(ApiException.class, () -> routeService.update(99L, validRequest())).getStatus());

        RouteStatusRequest statusReq = new RouteStatusRequest();
        statusReq.setActive(false);
        assertEquals(HttpStatus.NOT_FOUND,
                assertThrows(ApiException.class, () -> routeService.changeStatus(99L, statusReq)).getStatus());
        assertEquals(HttpStatus.NOT_FOUND,
                assertThrows(ApiException.class, () -> routeService.delete(99L)).getStatus());
    }
}
