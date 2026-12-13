package in.coder.gatekeeper.gateway.controller;

import in.coder.gatekeeper.gateway.dto.responseDto.HealthResponse;
import in.coder.gatekeeper.gateway.service.GatewayConfigurationLoader;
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
    private GatewayConfigurationLoader configurationLoader;

    @Test
    void readiness_returns503OutOfServiceWhenRoutesNotLoaded_and200UpWhenLoaded() {
        HealthController controller = new HealthController("Smart Gateway", "Gateway", configurationLoader);

        when(configurationLoader.isRoutesLoaded()).thenReturn(false);
        ResponseEntity<HealthResponse> degraded = controller.readiness();
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, degraded.getStatusCode());
        assertEquals("OUT_OF_SERVICE", degraded.getBody().getAppStatus());

        when(configurationLoader.isRoutesLoaded()).thenReturn(true);
        ResponseEntity<HealthResponse> ready = controller.readiness();
        assertEquals(HttpStatus.OK, ready.getStatusCode());
        assertEquals("UP", ready.getBody().getAppStatus());
    }
}
