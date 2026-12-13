package in.coder.gatekeeper.gateway.config;

import org.apache.hc.client5.http.DnsResolver;
import org.apache.hc.client5.http.SystemDefaultDnsResolver;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;

public class SsrfDnsResolver implements DnsResolver {

    private final boolean allowPrivate;
    private final DnsResolver delegate;

    public SsrfDnsResolver(boolean allowPrivate) {
        this(allowPrivate, SystemDefaultDnsResolver.INSTANCE);
    }

    SsrfDnsResolver(boolean allowPrivate, DnsResolver delegate) {
        this.allowPrivate = allowPrivate;
        this.delegate = delegate;
    }

    @Override
    public InetAddress[] resolve(String host) throws UnknownHostException {
        InetAddress[] addresses = delegate.resolve(host);
        if (allowPrivate) {
            return addresses;
        }
        if (addresses == null || addresses.length == 0) {
            throw new UnknownHostException("Host could not be resolved: " + host);
        }
        for (InetAddress address : addresses) {
            if (isProhibitedAddress(address)) {
                throw new UnknownHostException("Blocked outbound connection to prohibited address for host: " + host);
            }
        }
        return addresses;
    }

    @Override
    public String resolveCanonicalHostname(String host) throws UnknownHostException {
        return delegate.resolveCanonicalHostname(host);
    }

    static boolean isProhibitedAddress(InetAddress address) {
        if (address.isAnyLocalAddress()
                || address.isLoopbackAddress()
                || address.isLinkLocalAddress()
                || address.isSiteLocalAddress()
                || address.isMulticastAddress()) {
            return true;
        }
        byte[] raw = address.getAddress();
        if (raw.length == 4) {
            int b0 = raw[0] & 0xFF;
            int b1 = raw[1] & 0xFF;
            if (b0 == 100 && b1 >= 64 && b1 <= 127) {
                return true;
            }
            if (b0 == 169 && b1 == 254) {
                return true;
            }
            if (b0 == 0) {
                return true;
            }
        } else if (address instanceof Inet6Address) {
            int firstByte = raw[0] & 0xFF;
            if ((firstByte & 0xFE) == 0xFC) {
                return true;
            }
        }
        return false;
    }
}
