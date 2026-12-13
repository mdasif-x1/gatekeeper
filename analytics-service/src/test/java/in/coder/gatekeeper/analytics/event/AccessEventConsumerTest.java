package in.coder.gatekeeper.analytics.event;

import in.coder.gatekeeper.analytics.model.AccessEventDocument;
import in.coder.gatekeeper.analytics.repository.AccessEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AccessEventConsumerTest {

    @Mock
    private AccessEventRepository accessEventRepository;

    private AccessEventConsumer consumer;

    @BeforeEach
    void setUp() {
        consumer = new AccessEventConsumer(accessEventRepository, new ObjectMapper());
    }

    @Test
    void consume_validEvent_persistsAllFields() {
        String json = "{\"eventId\":\"evt-1\",\"correlationId\":\"corr-1\",\"organizationId\":1,\"routeId\":\"orders\",\"httpMethod\":\"GET\",\"requestPath\":\"/foodfast/orders/1\",\"statusCode\":200,\"outcome\":\"FORWARDED\",\"durationMs\":15,\"rateLimited\":false,\"idempotentReplay\":false,\"occurredAt\":\"2026-12-12T08:00:00Z\"}";

        consumer.consume(json);

        ArgumentCaptor<AccessEventDocument> captor = ArgumentCaptor.forClass(AccessEventDocument.class);
        verify(accessEventRepository).save(captor.capture());
        AccessEventDocument saved = captor.getValue();
        assertEquals("evt-1", saved.getEventId());
        assertEquals("corr-1", saved.getCorrelationId());
        assertEquals(1L, saved.getOrganizationId());
        assertEquals("orders", saved.getRouteId());
        assertEquals(200, saved.getStatusCode());
        assertEquals("FORWARDED", saved.getOutcome());
        assertEquals(15L, saved.getDurationMs());
        assertNotNull(saved.getOccurredAt());
    }

    @Test
    void consume_unmatchedRoute_persistsNullOrgAndRoute() {
        String json = "{\"eventId\":\"evt-2\",\"correlationId\":\"corr-2\",\"organizationId\":null,\"routeId\":null,\"httpMethod\":\"GET\",\"requestPath\":\"/unknown\",\"statusCode\":404,\"outcome\":\"ROUTE_NOT_FOUND\",\"durationMs\":2,\"rateLimited\":false,\"idempotentReplay\":false,\"occurredAt\":\"2026-12-12T08:00:00Z\"}";

        consumer.consume(json);

        ArgumentCaptor<AccessEventDocument> captor = ArgumentCaptor.forClass(AccessEventDocument.class);
        verify(accessEventRepository).save(captor.capture());
        assertNull(captor.getValue().getOrganizationId());
        assertNull(captor.getValue().getRouteId());
        assertEquals(404, captor.getValue().getStatusCode());
    }

    @Test
    void consume_duplicateEvent_isIdempotentNoOp() {
        when(accessEventRepository.save(any())).thenThrow(new DuplicateKeyException("dup"));
        String json = "{\"eventId\":\"evt-dup\",\"statusCode\":200,\"durationMs\":10,\"rateLimited\":false,\"idempotentReplay\":false}";

        assertDoesNotThrow(() -> consumer.consume(json));
    }

    @Test
    void consume_malformedJson_isDiscardedWithoutThrowing() {
        assertDoesNotThrow(() -> consumer.consume("{bad-json"));
        verify(accessEventRepository, never()).save(any());
    }

    @Test
    void consume_mongoFailure_propagatesForKafkaRetry() {
        when(accessEventRepository.save(any())).thenThrow(new RuntimeException("Mongo down"));
        String json = "{\"eventId\":\"evt-err\",\"statusCode\":200,\"durationMs\":10,\"rateLimited\":false,\"idempotentReplay\":false}";

        assertThrows(RuntimeException.class, () -> consumer.consume(json));
    }
}
