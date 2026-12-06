package com.raincheque.realtime;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.NoneNestedConditions;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.SimpMessagingTemplate;

/**
 * Registers exactly one {@link RealtimeBroadcaster}. The choice depends only on
 * {@code raincheque.realtime.enabled}, never on which other beans happen to be registered first:
 * <ul>
 *   <li>{@code true}: {@link StompRealtimeBroadcaster}. The same property loads
 *       {@link RealtimeWebSocketConfig}, whose {@code @EnableWebSocketMessageBroker} provides the
 *       {@link SimpMessagingTemplate}.</li>
 *   <li>anything else, or missing: {@link LoggingRealtimeBroadcaster}. The condition is the exact
 *       negation of the one above, so the two beans can never both exist or both be missing.</li>
 * </ul>
 */
@Configuration(proxyBeanMethods = false)
public class RealtimeBroadcasterConfig {

    @Bean
    @ConditionalOnProperty(prefix = "raincheque.realtime", name = "enabled", havingValue = "true")
    StompRealtimeBroadcaster stompRealtimeBroadcaster(SimpMessagingTemplate brokerMessagingTemplate,
                                                      RealtimeProperties properties,
                                                      ObjectProvider<MeterRegistry> meterRegistry) {
        return new StompRealtimeBroadcaster(brokerMessagingTemplate, properties,
                meterRegistry.getIfAvailable(SimpleMeterRegistry::new));
    }

    @Bean
    @Conditional(RealtimeDisabled.class)
    LoggingRealtimeBroadcaster loggingRealtimeBroadcaster() {
        return new LoggingRealtimeBroadcaster();
    }

    /** Matches when the STOMP broadcaster's condition does not. */
    static class RealtimeDisabled extends NoneNestedConditions {
        RealtimeDisabled() {
            super(ConfigurationPhase.REGISTER_BEAN);
        }

        @ConditionalOnProperty(prefix = "raincheque.realtime", name = "enabled", havingValue = "true")
        static class Enabled {
        }
    }
}
