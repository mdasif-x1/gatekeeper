package in.coder.gatekeeper.management.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.*;

class ProductionConfigValidatorTest {

    private MockEnvironment validProdEnv() {
        return new MockEnvironment()
                .withProperty("spring.datasource.url", "jdbc:mysql://db:3306/gatekeeper")
                .withProperty("spring.datasource.username", "dbuser")
                .withProperty("spring.datasource.password", "super-secret-db-pass")
                .withProperty("security.jwt.secret", "12345678901234567890123456789012")
                .withProperty("spring.kafka.bootstrap-servers", "kafka:9092");
    }

    @Test
    void validProdConfig_passes() {
        assertDoesNotThrow(() -> new ProductionConfigValidator(validProdEnv()).validate());
    }

    @Test
    void missingOrBlankProperties_failWithEnvVarNameAndNoSecretLeak() {
        String[][] cases = {
                {"spring.datasource.url", "GATEKEEPER_DB_URL"},
                {"spring.datasource.username", "GATEKEEPER_DB_USERNAME"},
                {"spring.datasource.password", "GATEKEEPER_DB_PASSWORD"},
                {"security.jwt.secret", "GATEKEEPER_JWT_SECRET"},
                {"spring.kafka.bootstrap-servers", "GATEKEEPER_KAFKA_SERVERS"}
        };
        for (String[] c : cases) {
            MockEnvironment missing = validProdEnv();
            missing.setProperty(c[0], "");
            IllegalStateException exEmpty = assertThrows(IllegalStateException.class,
                    () -> new ProductionConfigValidator(missing).validate());
            assertTrue(exEmpty.getMessage().contains(c[1]));
            assertFalse(exEmpty.getMessage().contains("super-secret"));

            MockEnvironment blank = validProdEnv();
            blank.setProperty(c[0], "   ");
            IllegalStateException exBlank = assertThrows(IllegalStateException.class,
                    () -> new ProductionConfigValidator(blank).validate());
            assertTrue(exBlank.getMessage().contains(c[1]));
        }
    }

    @Test
    void shortJwtSecret_fails() {
        MockEnvironment env = validProdEnv();
        env.setProperty("security.jwt.secret", "too-short-secret");
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> new ProductionConfigValidator(env).validate());
        assertTrue(ex.getMessage().contains("GATEKEEPER_JWT_SECRET"));
        assertFalse(ex.getMessage().contains("too-short-secret"));
    }
}
