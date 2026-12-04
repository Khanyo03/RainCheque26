package com.raincheque.realtime;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Registers {@link RealtimeProperties} (always, so defaults can be read and validated). WebSocket
 * beans must be annotated
 * {@code @ConditionalOnProperty(prefix = "raincheque.realtime", name = "enabled", havingValue = "true")}.
 * The broadcaster is chosen in {@link RealtimeBroadcasterConfig}.
 */
@Configuration
@EnableConfigurationProperties(RealtimeProperties.class)
public class RealtimeConfig {
}
