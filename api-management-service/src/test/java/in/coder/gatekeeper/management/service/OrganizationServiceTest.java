package in.coder.gatekeeper.management.service;

import in.coder.gatekeeper.management.dto.requestDto.OrganizationRequest;
import in.coder.gatekeeper.management.dto.requestDto.OrganizationStatusRequest;
import in.coder.gatekeeper.management.dto.requestDto.TenantAdminRequest;
import in.coder.gatekeeper.management.dto.responseDto.OrganizationResponse;
import in.coder.gatekeeper.management.dto.responseDto.TenantAdminResponse;
import in.coder.gatekeeper.management.entity.ManagementUser;
import in.coder.gatekeeper.management.entity.Organization;
import in.coder.gatekeeper.management.entity.OrganizationStatus;
import in.coder.gatekeeper.management.entity.Role;
import in.coder.gatekeeper.management.event.GatewayConfigurationEventService;
import in.coder.gatekeeper.management.exception.ApiException;
import in.coder.gatekeeper.management.repository.ManagementUserRepository;
import in.coder.gatekeeper.management.repository.OrganizationRepository;
import in.coder.gatekeeper.management.repository.RoleRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrganizationServiceTest {

    @Mock
    private OrganizationRepository organizationRepository;

    @Mock
    private ManagementUserRepository managementUserRepository;

    @Mock
    private RoleRepository roleRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private GatewayConfigurationEventService eventService;

    @InjectMocks
    private OrganizationService organizationService;

    @Test
    void createOrganization_setsPendingStatus() {
        OrganizationRequest request = new OrganizationRequest();
        request.setName("FoodFast");
        request.setSlug("foodfast");

        when(organizationRepository.existsByNameIgnoreCase("FoodFast")).thenReturn(false);
        when(organizationRepository.existsBySlugIgnoreCase("foodfast")).thenReturn(false);
        when(organizationRepository.save(any(Organization.class))).thenAnswer(inv -> {
            Organization org = inv.getArgument(0);
            org.setId(1L);
            return org;
        });

        OrganizationResponse response = organizationService.create(request);

        assertEquals(1L, response.getId());
        assertEquals("FoodFast", response.getName());
        assertEquals("foodfast", response.getSlug());
        assertEquals(OrganizationStatus.PENDING, response.getStatus());
    }

    @Test
    void createOrganization_duplicateName_throwsConflict() {
        OrganizationRequest request = new OrganizationRequest();
        request.setName("FoodFast");
        request.setSlug("foodfast");

        when(organizationRepository.existsByNameIgnoreCase("FoodFast")).thenReturn(true);

        ApiException ex = assertThrows(ApiException.class, () -> organizationService.create(request));
        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
    }

    @Test
    void changeStatus_toDeleted_throwsBadRequest() {
        Organization org = new Organization();
        org.setId(1L);
        org.setStatus(OrganizationStatus.ACTIVE);

        when(organizationRepository.findByIdAndStatusNot(1L, OrganizationStatus.DELETED))
                .thenReturn(Optional.of(org));

        OrganizationStatusRequest request = new OrganizationStatusRequest();
        request.setStatus(OrganizationStatus.DELETED);

        ApiException ex = assertThrows(ApiException.class, () -> organizationService.changeStatus(1L, request));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatus());
    }

    @Test
    void deleteOrganization_setsDeletedStatusAndDeletedAt() {
        Organization org = new Organization();
        org.setId(1L);
        org.setStatus(OrganizationStatus.ACTIVE);

        when(organizationRepository.findByIdAndStatusNot(1L, OrganizationStatus.DELETED))
                .thenReturn(Optional.of(org));

        organizationService.delete(1L);

        assertEquals(OrganizationStatus.DELETED, org.getStatus());
        assertNotNull(org.getDeletedAt());
    }

    @Test
    void createTenantAdmin_whenAlreadyExists_throwsConflict() {
        Organization org = new Organization();
        org.setId(1L);
        org.setStatus(OrganizationStatus.ACTIVE);

        when(organizationRepository.findByIdAndStatusNot(1L, OrganizationStatus.DELETED))
                .thenReturn(Optional.of(org));
        when(managementUserRepository.findByOrganizationId(1L))
                .thenReturn(Optional.of(new ManagementUser()));

        TenantAdminRequest request = new TenantAdminRequest();
        request.setUsername("foodfast-admin");
        request.setPassword("Password123!");

        ApiException ex = assertThrows(ApiException.class,
                () -> organizationService.createTenantAdmin(1L, request));
        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
    }

    @Test
    void createTenantAdmin_duplicateUsername_throwsConflict() {
        Organization org = new Organization();
        org.setId(1L);
        org.setStatus(OrganizationStatus.ACTIVE);

        when(organizationRepository.findByIdAndStatusNot(1L, OrganizationStatus.DELETED))
                .thenReturn(Optional.of(org));
        when(managementUserRepository.findByOrganizationId(1L)).thenReturn(Optional.empty());
        when(managementUserRepository.existsByUsername("taken-user")).thenReturn(true);

        TenantAdminRequest request = new TenantAdminRequest();
        request.setUsername("taken-user");
        request.setPassword("Password123!");

        ApiException ex = assertThrows(ApiException.class,
                () -> organizationService.createTenantAdmin(1L, request));
        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
    }

    @Test
    void getUpdateDeleteTenantAdmin_workAsExpected() {
        Organization org = new Organization();
        org.setId(1L);
        org.setStatus(OrganizationStatus.ACTIVE);

        Role role = new Role();
        role.setId(2L);
        role.setName("TENANT_ADMIN");

        ManagementUser user = new ManagementUser();
        user.setId(10L);
        user.setOrganization(org);
        user.setRole(role);
        user.setUsername("old-admin");
        user.setEnabled(true);

        when(organizationRepository.findByIdAndStatusNot(1L, OrganizationStatus.DELETED))
                .thenReturn(Optional.of(org));
        when(managementUserRepository.findByOrganizationId(1L)).thenReturn(Optional.of(user));
        when(managementUserRepository.existsByUsername("new-admin")).thenReturn(false);
        when(passwordEncoder.encode("NewPassword123!")).thenReturn("encoded-hash");

        TenantAdminResponse fetched = organizationService.getTenantAdmin(1L);
        assertEquals("old-admin", fetched.getUsername());

        TenantAdminRequest updateReq = new TenantAdminRequest();
        updateReq.setUsername("new-admin");
        updateReq.setPassword("NewPassword123!");
        updateReq.setEnabled(false);

        TenantAdminResponse updated = organizationService.updateTenantAdmin(1L, updateReq);
        assertEquals("new-admin", updated.getUsername());
        assertFalse(updated.isEnabled());

        organizationService.deleteTenantAdmin(1L);
        verify(managementUserRepository).delete(user);
    }
}
