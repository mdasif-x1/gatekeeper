package in.coder.gatekeeper.gateway.event;

import in.coder.gatekeeper.gateway.service.GatewayConfigurationLoader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class ConfigurationEventConsumerTest {

    @Mock
    private GatewayConfigurationLoader configurationLoader;

    @Test
    void configurationChanged_triggersRefresh() {
        ConfigurationEventConsumer consumer = new ConfigurationEventConsumer(configurationLoader);

        consumer.configurationChanged("{\"eventType\":\"GATEWAY_CONFIGURATION_CHANGED\"}");

        verify(configurationLoader).refresh();
    }
}
