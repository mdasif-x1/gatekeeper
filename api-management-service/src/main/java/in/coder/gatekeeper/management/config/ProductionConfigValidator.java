package in.coder.gatekeeper.management.config;

import jakarta.annotation.PostConstruct;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Map;

@Component
@Profile("prod")
public class ProductionConfigValidator {

    private static final int MIN_JWT_SECRET_BYTES = 32;

    private static final Map<String, String> REQUIRED_PROPERTIES = Map.of(
            "spring.datasource.url", "GATEKEEPER_DB_URL",
            "spring.datasource.username", "GATEKEEPER_DB_USERNAME",
            "spring.datasource.password", "GATEKEEPER_DB_PASSWORD",
            "security.jwt.secret", "GATEKEEPER_JWT_SECRET",
            "spring.kafka.bootstrap-servers", "GATEKEEPER_KAFKA_SERVERS"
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

        String jwtSecret = environment.getProperty("security.jwt.secret");
        if (jwtSecret.getBytes(StandardCharsets.UTF_8).length < MIN_JWT_SECRET_BYTES) {
            throw new IllegalStateException(
                    "GATEKEEPER_JWT_SECRET must be at least 32 UTF-8 bytes for HS256");
        }
    }
}
