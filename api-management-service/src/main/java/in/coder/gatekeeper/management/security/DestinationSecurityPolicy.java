package in.coder.gatekeeper.management.security;

import in.coder.gatekeeper.management.exception.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Locale;

@Component
public class DestinationSecurityPolicy {

    private final boolean allowPrivate;

    public DestinationSecurityPolicy(@Value("${gatekeeper.security.ssrf.allow-private:false}") boolean allowPrivate) {
        this.allowPrivate = allowPrivate;
    }

    public void validate(String targetBaseUrl) {
        if (targetBaseUrl == null || targetBaseUrl.trim().isEmpty()) {
            throw invalidUrl();
        }

        URI uri;
        try {
            uri = URI.create(targetBaseUrl.trim());
        } catch (IllegalArgumentException ex) {
            throw invalidUrl();
        }

        String scheme = uri.getScheme();
        if (scheme == null || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))) {
            throw invalidUrl();
        }

        if (uri.getUserInfo() != null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "targetBaseUrl must not contain embedded credentials");
        }

        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw invalidUrl();
        }

        if (allowPrivate) {
            return;
        }

        InetAddress[] addresses;
        try {
            addresses = InetAddress.getAllByName(host);
        } catch (UnknownHostException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "targetBaseUrl host could not be resolved");
        }

        if (addresses.length == 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "targetBaseUrl host could not be resolved");
        }

        for (InetAddress address : addresses) {
            if (isProhibitedAddress(address)) {
                throw new ApiException(HttpStatus.BAD_REQUEST,
                        "targetBaseUrl resolves to a prohibited network address");
            }
        }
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
            // 100.64.0.0/10 (CGNAT / shared address space)
            if (b0 == 100 && b1 >= 64 && b1 <= 127) {
                return true;
            }
            // 169.254.0.0/16 (link-local / cloud metadata)
            if (b0 == 169 && b1 == 254) {
                return true;
            }
            // 0.0.0.0/8
            if (b0 == 0) {
                return true;
            }
        } else if (address instanceof Inet6Address) {
            int firstByte = raw[0] & 0xFF;
            // fc00::/7 (Unique Local Addresses)
            if ((firstByte & 0xFE) == 0xFC) {
                return true;
            }
        }
        return false;
    }

    private ApiException invalidUrl() {
        return new ApiException(HttpStatus.BAD_REQUEST, "targetBaseUrl must be a valid HTTP or HTTPS URL");
    }
}
