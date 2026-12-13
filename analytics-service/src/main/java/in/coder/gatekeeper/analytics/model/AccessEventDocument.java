package in.coder.gatekeeper.analytics.model;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Document(collection = "access_events")
public class AccessEventDocument {

    @Id
    private String id;

    @Indexed(unique = true)
    private String eventId;

    private String correlationId;

    @Indexed
    private Long organizationId;

    private String routeId;
    private String httpMethod;
    private String requestPath;
    private int statusCode;
    private String outcome;
    private long durationMs;
    private boolean rateLimited;
    private boolean idempotentReplay;

    @Indexed
    private Instant occurredAt;
}
