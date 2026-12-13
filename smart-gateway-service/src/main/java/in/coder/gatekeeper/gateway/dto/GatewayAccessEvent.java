package in.coder.gatekeeper.gateway.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class GatewayAccessEvent {

    private String eventId;
    private String correlationId;
    private Long organizationId;
    private String routeId;
    private String httpMethod;
    private String requestPath;
    private int statusCode;
    private String outcome;
    private long durationMs;
    private boolean rateLimited;
    private boolean idempotentReplay;
    private Instant occurredAt;
}
