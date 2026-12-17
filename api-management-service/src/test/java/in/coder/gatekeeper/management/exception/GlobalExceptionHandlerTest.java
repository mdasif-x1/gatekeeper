package in.coder.gatekeeper.management.exception;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void handleApiException_mapsStatusAndMessage() {
        ResponseEntity<Map<String, Object>> forbidden = handler.handleApiException(
                new ApiException(HttpStatus.FORBIDDEN, "Access denied"));
        assertEquals(HttpStatus.FORBIDDEN, forbidden.getStatusCode());
        assertEquals(403, forbidden.getBody().get("status"));
        assertEquals("Forbidden", forbidden.getBody().get("error"));
        assertEquals("Access denied", forbidden.getBody().get("message"));

        ResponseEntity<Map<String, Object>> notFound = handler.handleApiException(
                new ApiException(HttpStatus.NOT_FOUND, "Route not found"));
        assertEquals(HttpStatus.NOT_FOUND, notFound.getStatusCode());
        assertEquals(404, notFound.getBody().get("status"));

        ResponseEntity<Map<String, Object>> nullMsg = handler.handleApiException(
                new ApiException(HttpStatus.BAD_REQUEST, null));
        assertEquals(HttpStatus.BAD_REQUEST, nullMsg.getStatusCode());
        assertEquals("", nullMsg.getBody().get("message"));
    }
}
