package in.coder.gatekeeper.management.controller;

import in.coder.gatekeeper.management.dto.responseDto.HealthResponse;
import in.coder.gatekeeper.management.service.HealthService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;

@RestController
@RequestMapping("/health")
public class HealthController {

    public final HealthService healthService;

    public HealthController(HealthService healthService){
        this.healthService = healthService;
    }

    @GetMapping
    public ResponseEntity<HealthResponse> health() {
        String dbStatus = healthService.getHealth();

        return ResponseEntity.ok(new HealthResponse("UP", dbStatus, LocalDateTime.now()));
    }

    @GetMapping("/readiness")
    public ResponseEntity<HealthResponse> readiness() {
        String dbStatus = healthService.getHealth();
        if ("UP".equalsIgnoreCase(dbStatus)) {
            return ResponseEntity.ok(new HealthResponse("UP", dbStatus, LocalDateTime.now()));
        }
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(new HealthResponse("OUT_OF_SERVICE", dbStatus, LocalDateTime.now()));
    }
}
