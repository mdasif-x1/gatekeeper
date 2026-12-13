package in.coder.gatekeeper.gateway.config;

import jakarta.annotation.PostConstruct;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
@Profile("prod")
public class ProductionConfigValidator {

    private static final Map<String, String> REQUIRED_PROPERTIES = Map.of(
            "management.api.username", "GATEKEEPER_GATEWAY_USERNAME",
            "management.api.password", "GATEKEEPER_GATEWAY_PASSWORD",
            "management.api.base-url", "GATEKEEPER_MANAGEMENT_URL",
            "spring.kafka.bootstrap-servers", "GATEKEEPER_KAFKA_SERVERS",
            "spring.data.redis.host", "GATEKEEPER_REDIS_HOST"
    );

    private final Environment environment;

    public ProductionConfigValidator(Environment environment) {
        this.environment = environment;
    }

    @PostConstruct
    public void validate() {
        for (Map.Entry<String, String> entry : REQUIRED_PROPERTIES.entrySet()) {
            String value = environment.getProperty(entry.getKey());
            if (value == null || value.trim().isEmpty()) {
                throw new IllegalStateException(
                        "Missing or blank required production environment variable: " + entry.getValue());
            }
        }

        String redisPort = environment.getProperty("spring.data.redis.port", "6379");
        try {
            int port = Integer.parseInt(redisPort.trim());
            if (port < 1 || port > 65535) {
                throw new IllegalStateException("GATEKEEPER_REDIS_PORT must be between 1 and 65535");
            }
        } catch (NumberFormatException ex) {
            throw new IllegalStateException("GATEKEEPER_REDIS_PORT must be a valid integer port");
        }
    }
}
