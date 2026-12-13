package in.coder.gatekeeper.gateway.event;

import in.coder.gatekeeper.gateway.dto.GatewayAccessEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AccessEventPublisherTest {

    @Mock
    private KafkaTemplate<String, String> kafkaTemplate;

    @Test
    void publish_matchedAndUnmatchedKeys_andHandlesFailuresWithoutThrowing() {
        AccessEventPublisher publisher = new AccessEventPublisher(
                kafkaTemplate, new ObjectMapper(), "gateway-access-events");

        when(kafkaTemplate.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.completedFuture(null));

        GatewayAccessEvent matched = new GatewayAccessEvent(
                "evt-1", "corr-1", 1L, "orders", "GET", "/foodfast/orders/1",
                200, "FORWARDED", 12L, false, false, Instant.now());
        publisher.publish(matched);
        verify(kafkaTemplate).send(eq("gateway-access-events"), eq("1:orders"), anyString());

        GatewayAccessEvent unmatched = new GatewayAccessEvent(
                "evt-2", "corr-2", null, null, "GET", "/unknown",
                404, "ROUTE_NOT_FOUND", 2L, false, false, Instant.now());
        publisher.publish(unmatched);
        verify(kafkaTemplate).send(eq("gateway-access-events"), eq("unmatched"), anyString());

        // Async failure does not throw
        CompletableFuture failedFuture = new CompletableFuture();
        failedFuture.completeExceptionally(new RuntimeException("Kafka async error"));
        when(kafkaTemplate.send(anyString(), anyString(), anyString())).thenReturn(failedFuture);
        assertDoesNotThrow(() -> publisher.publish(matched));

        // Sync exception does not throw
        when(kafkaTemplate.send(anyString(), anyString(), anyString())).thenThrow(new RuntimeException("Kafka sync error"));
        assertDoesNotThrow(() -> publisher.publish(matched));
    }
}
