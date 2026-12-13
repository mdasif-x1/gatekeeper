package in.coder.gatekeeper.analytics.event;

import in.coder.gatekeeper.analytics.model.AccessEventDocument;
import in.coder.gatekeeper.analytics.repository.AccessEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Component
public class AccessEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(AccessEventConsumer.class);

    private final AccessEventRepository accessEventRepository;
    private final ObjectMapper objectMapper;

    public AccessEventConsumer(AccessEventRepository accessEventRepository, ObjectMapper objectMapper) {
        this.accessEventRepository = accessEventRepository;
        this.objectMapper = objectMapper;
    }

    @KafkaListener(
            topics = "${gateway.kafka.access-topic:gateway-access-events}",
            groupId = "${gateway.kafka.access-group:analytics-access-consumer}"
    )
    public void consume(String payload) {
        AccessEventDocument document;
        try {
            document = objectMapper.readValue(payload, AccessEventDocument.class);
        } catch (JacksonException ex) {
            log.warn("Discarding malformed gateway access event: {}", ex.getMessage());
            return;
        }

        if (document == null || document.getEventId() == null || document.getEventId().isBlank()) {
            log.warn("Discarding gateway access event with missing eventId");
            return;
        }

        try {
            accessEventRepository.save(document);
        } catch (DuplicateKeyException ex) {
            log.debug("Duplicate gateway access event ignored: {}", document.getEventId());
        }
    }
}
