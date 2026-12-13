package in.coder.gatekeeper.analytics.controller;

import in.coder.gatekeeper.analytics.dto.responseDto.HealthResponse;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class HealthControllerTest {

    @Mock
    private MongoTemplate mongoTemplate;

    @Test
    void health_remains200Up() {
        HealthController controller = new HealthController("Analytics Service", "Analytics", mongoTemplate);
        ResponseEntity<HealthResponse> response = controller.health();
        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals("UP", response.getBody().getAppStatus());
    }

    @Test
    void readiness_returns200UpWhenMongoPingSucceeds_and503OutOfServiceWhenFails() {
        HealthController controller = new HealthController("Analytics Service", "Analytics", mongoTemplate);

        when(mongoTemplate.executeCommand(any(Document.class))).thenReturn(new Document("ok", 1.0));
        ResponseEntity<HealthResponse> up = controller.readiness();
        assertEquals(HttpStatus.OK, up.getStatusCode());
        assertEquals("UP", up.getBody().getAppStatus());

        when(mongoTemplate.executeCommand(any(Document.class))).thenThrow(new RuntimeException("Mongo down"));
        ResponseEntity<HealthResponse> down = controller.readiness();
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, down.getStatusCode());
        assertEquals("OUT_OF_SERVICE", down.getBody().getAppStatus());
    }
}
