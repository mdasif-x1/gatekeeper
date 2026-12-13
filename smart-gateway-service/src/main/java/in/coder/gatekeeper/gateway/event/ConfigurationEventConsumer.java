package in.coder.gatekeeper.gateway.event;

import in.coder.gatekeeper.gateway.service.GatewayConfigurationLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class ConfigurationEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(ConfigurationEventConsumer.class);

    private final GatewayConfigurationLoader configurationLoader;

    public ConfigurationEventConsumer(GatewayConfigurationLoader configurationLoader) {
        this.configurationLoader = configurationLoader;
    }

    @KafkaListener(topics = "${gateway.kafka.configuration-topic}",
            groupId = "${gateway.kafka.configuration-group}")
    public void configurationChanged(String event) {
        log.info("Gateway configuration notification received: {}", event);
        try {
            configurationLoader.refresh();
            log.info("Gateway configuration updated");
        } catch (Exception ex) {
            log.error("Failed to refresh Gateway configuration after event: {}", ex.getMessage());
        }
    }
}
