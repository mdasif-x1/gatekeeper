package in.coder.gatekeeper.gateway.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.*;

class ProductionConfigValidatorTest {

    private MockEnvironment validProdEnv() {
        return new MockEnvironment()
                .withProperty("management.api.username", "gateway-service")
                .withProperty("management.api.password", "super-secret-gw-pass")
                .withProperty("management.api.base-url", "https://mgmt.internal:8085")
                .withProperty("spring.kafka.bootstrap-servers", "kafka:9092")
                .withProperty("spring.data.redis.host", "redis.internal");
    }

    @Test
    void validProdConfig_withDefaultRedisPort_passes() {
        assertDoesNotThrow(() -> new ProductionConfigValidator(validProdEnv()).validate());
    }

    @Test
    void validExplicitRedisPort_passes_andInvalidPort_fails() {
        MockEnvironment validPort = validProdEnv().withProperty("spring.data.redis.port", "6380");
        assertDoesNotThrow(() -> new ProductionConfigValidator(validPort).validate());

        MockEnvironment outOfRange = validProdEnv().withProperty("spring.data.redis.port", "70000");
        assertThrows(IllegalStateException.class, () -> new ProductionConfigValidator(outOfRange).validate());

        MockEnvironment nonNumeric = validProdEnv().withProperty("spring.data.redis.port", "abc");
        assertThrows(IllegalStateException.class, () -> new ProductionConfigValidator(nonNumeric).validate());
    }

    @Test
    void missingOrBlankProperties_failWithEnvVarName() {
        String[][] cases = {
                {"management.api.username", "GATEKEEPER_GATEWAY_USERNAME"},
                {"management.api.password", "GATEKEEPER_GATEWAY_PASSWORD"},
                {"management.api.base-url", "GATEKEEPER_MANAGEMENT_URL"},
                {"spring.kafka.bootstrap-servers", "GATEKEEPER_KAFKA_SERVERS"},
                {"spring.data.redis.host", "GATEKEEPER_REDIS_HOST"}
        };
        for (String[] c : cases) {
            MockEnvironment blank = validProdEnv();
            blank.setProperty(c[0], "   ");
            IllegalStateException ex = assertThrows(IllegalStateException.class,
                    () -> new ProductionConfigValidator(blank).validate());
            assertTrue(ex.getMessage().contains(c[1]));
            assertFalse(ex.getMessage().contains("super-secret"));
        }
    }
}
