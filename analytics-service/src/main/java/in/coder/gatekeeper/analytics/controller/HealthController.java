package in.coder.gatekeeper.analytics.controller;

import in.coder.gatekeeper.analytics.dto.responseDto.HealthResponse;
import org.bson.Document;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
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
    private final MongoTemplate mongoTemplate;

    public HealthController(@Value("${info.app.name}") String serviceName,
                            @Value("${info.app.description}") String serviceDescription,
                            MongoTemplate mongoTemplate) {
        this.serviceName = serviceName;
        this.serviceDescription = serviceDescription;
        this.mongoTemplate = mongoTemplate;
    }

    @GetMapping
    public ResponseEntity<HealthResponse> health() {
        return ResponseEntity.ok(
                new HealthResponse(serviceName, serviceDescription,"UP")
        );
    }

    @GetMapping("/readiness")
    public ResponseEntity<HealthResponse> readiness() {
        try {
            mongoTemplate.executeCommand(new Document("ping", 1));
            return ResponseEntity.ok(new HealthResponse(serviceName, serviceDescription, "UP"));
        } catch (Exception ex) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(new HealthResponse(serviceName, serviceDescription, "OUT_OF_SERVICE"));
        }
    }
}
