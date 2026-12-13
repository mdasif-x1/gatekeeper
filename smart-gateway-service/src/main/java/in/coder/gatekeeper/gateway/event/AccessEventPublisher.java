package in.coder.gatekeeper.gateway.event;

import in.coder.gatekeeper.gateway.dto.GatewayAccessEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
public class AccessEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(AccessEventPublisher.class);

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;
    private final String topic;

    public AccessEventPublisher(KafkaTemplate<String, String> kafkaTemplate,
                                ObjectMapper objectMapper,
                                @Value("${gateway.kafka.access-topic:gateway-access-events}") String topic) {
        this.kafkaTemplate = kafkaTemplate;
        this.objectMapper = objectMapper;
        this.topic = topic;
    }

    public void publish(GatewayAccessEvent event) {
        String key = (event.getOrganizationId() != null && event.getRouteId() != null)
                ? event.getOrganizationId() + ":" + event.getRouteId()
                : "unmatched";
        try {
            String payload = objectMapper.writeValueAsString(event);
            kafkaTemplate.send(topic, key, payload).whenComplete((result, ex) -> {
                if (ex != null) {
                    log.warn("Failed to publish gateway access event {} to topic {}: {}",
                            event.getEventId(), topic, ex.getMessage());
                }
            });
        } catch (Exception ex) {
            log.warn("Could not serialize or send gateway access event {}: {}",
                    event.getEventId(), ex.getMessage());
        }
    }
}
