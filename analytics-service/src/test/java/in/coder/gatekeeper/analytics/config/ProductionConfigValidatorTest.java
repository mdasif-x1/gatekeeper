package in.coder.gatekeeper.analytics.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.*;

class ProductionConfigValidatorTest {

    private MockEnvironment validProdEnv() {
        return new MockEnvironment()
                .withProperty("spring.data.mongodb.uri", "mongodb://mongo:27017/gatekeeper_analytics")
                .withProperty("spring.kafka.bootstrap-servers", "kafka:9092")
                .withProperty("security.jwt.secret", "12345678901234567890123456789012");
    }

    @Test
    void validProdConfig_passes() {
        assertDoesNotThrow(() -> new ProductionConfigValidator(validProdEnv()).validate());
    }

    @Test
    void missingOrBlankProperties_failWithEnvVarName() {
        String[][] cases = {
                {"spring.data.mongodb.uri", "GATEKEEPER_MONGO_URI"},
                {"spring.kafka.bootstrap-servers", "GATEKEEPER_KAFKA_SERVERS"},
                {"security.jwt.secret", "GATEKEEPER_JWT_SECRET"}
        };
        for (String[] c : cases) {
            MockEnvironment blank = validProdEnv();
            blank.setProperty(c[0], "  ");
            IllegalStateException ex = assertThrows(IllegalStateException.class,
                    () -> new ProductionConfigValidator(blank).validate());
            assertTrue(ex.getMessage().contains(c[1]));
        }
    }

    @Test
    void shortJwtSecret_fails() {
        MockEnvironment env = validProdEnv();
        env.setProperty("security.jwt.secret", "short-secret");
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> new ProductionConfigValidator(env).validate());
        assertTrue(ex.getMessage().contains("GATEKEEPER_JWT_SECRET"));
        assertFalse(ex.getMessage().contains("short-secret"));
    }
}
