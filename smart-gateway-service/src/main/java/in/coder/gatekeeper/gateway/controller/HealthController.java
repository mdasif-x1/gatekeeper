package in.coder.gatekeeper.gateway.controller;

import in.coder.gatekeeper.gateway.dto.responseDto.HealthResponse;
import in.coder.gatekeeper.gateway.service.GatewayConfigurationLoader;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/health")
public class HealthController {

    private final String serviceName;
    private final String serviceDescription;
    private final GatewayConfigurationLoader configurationLoader;

    public HealthController(@Value("${info.app.name}") String serviceName,
                            @Value("${info.app.description}") String serviceDescription,
                            GatewayConfigurationLoader configurationLoader){
        this.serviceName = serviceName;
        this.serviceDescription = serviceDescription;
        this.configurationLoader = configurationLoader;
    }

    @GetMapping
    public ResponseEntity<HealthResponse> health() {
        return ResponseEntity.ok(
                new HealthResponse(serviceName, serviceDescription, "UP"));
    }

    @GetMapping("/readiness")
    public ResponseEntity<HealthResponse> readiness() {
        if (configurationLoader.isRoutesLoaded()) {
            return ResponseEntity.ok(new HealthResponse(serviceName, serviceDescription, "UP"));
        }
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(new HealthResponse(serviceName, serviceDescription, "OUT_OF_SERVICE"));
    }
}
