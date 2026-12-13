package in.coder.gatekeeper.management.event;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.util.concurrent.CompletableFuture;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GatewayConfigurationKafkaPublisherTest {

    @Mock
    private KafkaTemplate<String, String> kafkaTemplate;

    @Test
    void publish_sendsSerializedEventToConfiguredTopicWithExpectedKey() {
        when(kafkaTemplate.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.completedFuture(null));

        GatewayConfigurationKafkaPublisher publisher = new GatewayConfigurationKafkaPublisher(
                kafkaTemplate, new ObjectMapper(), "gateway-configuration-events");

        GatewayConfigurationChangeEvent event = new GatewayConfigurationChangeEvent(
                "evt-1", "GATEWAY_CONFIGURATION_CHANGED", "ROUTE_CREATED",
                1L, "orders", 1L, LocalDateTime.now());

        publisher.publish(event);

        verify(kafkaTemplate).send(
                eq("gateway-configuration-events"),
                eq("1:orders"),
                anyString());
    }
}
