package in.coder.gatekeeper.management.security;

import in.coder.gatekeeper.management.exception.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DestinationSecurityPolicyTest {

    private final DestinationSecurityPolicy policy = new DestinationSecurityPolicy(false);

    @Test
    void rejectsUnsupportedSchemesAndMalformedUrls() {
        assertBadRequest("ftp://example.com");
        assertBadRequest("file:///etc/passwd");
        assertBadRequest("not a url");
        assertBadRequest("");
    }

    @Test
    void rejectsEmbeddedCredentials() {
        assertBadRequest("https://user:pass@example.com/api");
    }

    @Test
    void rejectsLoopbackPrivateLinkLocalAndMetadataAddresses() {
        assertBadRequest("http://localhost:9001");
        assertBadRequest("http://127.0.0.1:8080");
        assertBadRequest("http://[::1]:8080");
        assertBadRequest("http://10.0.0.1/internal");
        assertBadRequest("http://172.16.0.1/internal");
        assertBadRequest("http://192.168.1.1/internal");
        assertBadRequest("http://169.254.169.254/latest/meta-data/");
        assertBadRequest("http://[fe80::1]/");
        assertBadRequest("http://[fc00::1]/");
        assertBadRequest("http://0.0.0.0:8080");
    }

    @Test
    void rejectsIpv4MappedIpv6Loopback() {
        assertBadRequest("http://[::ffff:127.0.0.1]:8080");
        assertBadRequest("http://[::ffff:169.254.169.254]/");
    }

    @Test
    void allowsValidPublicHttpsUrl() {
        assertDoesNotThrow(() -> policy.validate("https://example.com"));
    }

    private void assertBadRequest(String url) {
        ApiException ex = assertThrows(ApiException.class, () -> policy.validate(url));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatus());
    }
}
