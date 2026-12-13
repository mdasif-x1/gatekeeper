package in.coder.gatekeeper.management.controller;

import in.coder.gatekeeper.management.dto.responseDto.HealthResponse;
import in.coder.gatekeeper.management.service.HealthService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class HealthControllerTest {

    @Mock
    private HealthService healthService;

    @Test
    void health_remains200UpEvenWhenDbIsDown() {
        when(healthService.getHealth()).thenReturn("DOWN");
        HealthController controller = new HealthController(healthService);

        ResponseEntity<HealthResponse> response = controller.health();
        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals("UP", response.getBody().getServiceStatus());
        assertEquals("DOWN", response.getBody().getDbStatus());
    }

    @Test
    void readiness_returns200UpWhenDbUp_and503OutOfServiceWhenDbDown() {
        HealthController controller = new HealthController(healthService);

        when(healthService.getHealth()).thenReturn("UP");
        ResponseEntity<HealthResponse> up = controller.readiness();
        assertEquals(HttpStatus.OK, up.getStatusCode());
        assertEquals("UP", up.getBody().getServiceStatus());
        assertEquals("UP", up.getBody().getDbStatus());

        when(healthService.getHealth()).thenReturn("DOWN");
        ResponseEntity<HealthResponse> down = controller.readiness();
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, down.getStatusCode());
        assertEquals("OUT_OF_SERVICE", down.getBody().getServiceStatus());
        assertEquals("DOWN", down.getBody().getDbStatus());
    }
}
