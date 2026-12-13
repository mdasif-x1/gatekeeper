package in.coder.gatekeeper.gateway.config;

import org.apache.hc.client5.http.DnsResolver;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.UnknownHostException;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SsrfDnsResolverTest {

    @Test
    void blocksLoopbackPrivateLinkLocalAndMetadataAddresses() {
        SsrfDnsResolver resolver = new SsrfDnsResolver(false);
        assertThrows(UnknownHostException.class, () -> resolver.resolve("127.0.0.1"));
        assertThrows(UnknownHostException.class, () -> resolver.resolve("::1"));
        assertThrows(UnknownHostException.class, () -> resolver.resolve("10.0.0.1"));
        assertThrows(UnknownHostException.class, () -> resolver.resolve("172.16.0.1"));
        assertThrows(UnknownHostException.class, () -> resolver.resolve("192.168.1.1"));
        assertThrows(UnknownHostException.class, () -> resolver.resolve("169.254.169.254"));
        assertThrows(UnknownHostException.class, () -> resolver.resolve("::ffff:127.0.0.1"));
    }

    @Test
    void blocksMultipleDnsResultsIfAnyAddressIsProhibited() throws Exception {
        InetAddress publicIp = InetAddress.getByName("93.184.216.34");
        InetAddress privateIp = InetAddress.getByName("10.0.0.5");
        DnsResolver delegate = new DnsResolver() {
            @Override
            public InetAddress[] resolve(String host) {
                return new InetAddress[]{publicIp, privateIp};
            }

            @Override
            public String resolveCanonicalHostname(String host) {
                return host;
            }
        };

        SsrfDnsResolver resolver = new SsrfDnsResolver(false, delegate);
        assertThrows(UnknownHostException.class, () -> resolver.resolve("rebind.example.com"));
    }

    @Test
    void allowsValidPublicAddress() throws Exception {
        InetAddress publicIp = InetAddress.getByName("93.184.216.34");
        DnsResolver delegate = new DnsResolver() {
            @Override
            public InetAddress[] resolve(String host) {
                return new InetAddress[]{publicIp};
            }

            @Override
            public String resolveCanonicalHostname(String host) {
                return host;
            }
        };

        SsrfDnsResolver resolver = new SsrfDnsResolver(false, delegate);
        assertArrayEquals(new InetAddress[]{publicIp}, resolver.resolve("example.com"));
    }
}
