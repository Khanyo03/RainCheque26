package com.raincheque.realtime;

import jakarta.annotation.PreDestroy;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketTransportRegistration;

import com.raincheque.config.CorsProperties;

import java.util.List;

/**
 * Public, read-only STOMP endpoint for discovery updates.
 *
 * <p>Endpoints (a SockJS endpoint does not accept plain WebSocket clients on its own path, hence two):
 * <ul>
 *   <li>{@code <endpoint>} (default {@code /ws}): native WebSocket, always registered</li>
 *   <li>{@code <endpoint>-sockjs} (default {@code /ws-sockjs}): SockJS with fallbacks, only when
 *       {@code raincheque.realtime.sockjs-enabled=true} (default false)</li>
 * </ul>
 * No message converter is configured here, so Boot's {@code ObjectMapper} writes the payloads.
 * There is no application destination prefix, so no {@code @MessageMapping} can receive client messages.
 */
@Configuration
@EnableWebSocketMessageBroker
@ConditionalOnProperty(prefix = "raincheque.realtime", name = "enabled", havingValue = "true")
public class RealtimeWebSocketConfig implements WebSocketMessageBrokerConfigurer {

    /** Largest inbound STOMP message in bytes. Clients only send small control frames. */
    static final int MESSAGE_SIZE_LIMIT = 8 * 1024;
    /** Per-session outbound buffer in bytes; a slower client is disconnected beyond this. */
    static final int SEND_BUFFER_SIZE_LIMIT = 512 * 1024;
    /** Max time in ms to send one message to a client before the session is closed. */
    static final int SEND_TIME_LIMIT_MS = 10_000;
    /** Time in ms a new socket may stay open without sending a STOMP CONNECT. */
    static final int TIME_TO_FIRST_MESSAGE_MS = 30_000;

    private static final org.slf4j.Logger log =
            org.slf4j.LoggerFactory.getLogger(RealtimeWebSocketConfig.class);

    private final RealtimeProperties properties;

    private final List<String> corsAllowedOrigins;

    private ThreadPoolTaskScheduler heartbeatScheduler;

    /** Per-IP concurrent session cap (raincheque.ratelimit.websocket.max-connections-per-ip). */
    private final WebSocketConnectionLimiter connectionLimiter;

    public RealtimeWebSocketConfig(RealtimeProperties properties,
                                   org.springframework.beans.factory.ObjectProvider<CorsProperties> corsProperties,
                                   @org.springframework.beans.factory.annotation.Value(
                                           "${raincheque.ratelimit.websocket.max-connections-per-ip:5}") int maxConnectionsPerIp) {
        this.properties = properties;
        this.connectionLimiter = new WebSocketConnectionLimiter(maxConnectionsPerIp);
        CorsProperties cors = corsProperties.getIfAvailable();
        this.corsAllowedOrigins = cors == null ? List.of() : cors.getAllowedOrigins();
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        String[] origins = originPatterns();
        var nativeEndpoint = registry.addEndpoint(properties.getEndpoint())
                .addInterceptors(connectionLimiter.handshakeInterceptor());
        if (origins.length > 0) {
            nativeEndpoint.setAllowedOriginPatterns(origins);
        }
        if (properties.isSockjsEnabled()) {
            var sockJsEndpoint = registry.addEndpoint(properties.sockJsEndpoint())
                    .addInterceptors(connectionLimiter.handshakeInterceptor());
            if (origins.length > 0) {
                sockJsEndpoint.setAllowedOriginPatterns(origins);
            }
            sockJsEndpoint.withSockJS();
        }
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        // The scheduler is deliberately not a bean so it cannot become the application's default
        // TaskScheduler for @Scheduled jobs.
        heartbeatScheduler = new ThreadPoolTaskScheduler();
        heartbeatScheduler.setPoolSize(1);
        heartbeatScheduler.setThreadNamePrefix("realtime-heartbeat-");
        heartbeatScheduler.initialize();
        long heartbeat = properties.getHeartbeatMs();
        registry.enableSimpleBroker("/topic")
                .setHeartbeatValue(new long[] {heartbeat, heartbeat})
                .setTaskScheduler(heartbeatScheduler);
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(new ReadOnlyStompInterceptor(properties.getTopic()));
    }

    @Override
    public void configureWebSocketTransport(WebSocketTransportRegistration registration) {
        registration.setMessageSizeLimit(MESSAGE_SIZE_LIMIT)
                .setSendBufferSizeLimit(SEND_BUFFER_SIZE_LIMIT)
                .setSendTimeLimit(SEND_TIME_LIMIT_MS)
                .setTimeToFirstMessage(TIME_TO_FIRST_MESSAGE_MS)
                .addDecoratorFactory(connectionLimiter::decorate);
    }

    @PreDestroy
    void shutdown() {
        if (heartbeatScheduler != null) {
            heartbeatScheduler.shutdown();
        }
    }

    private String[] originPatterns() {
        List<String> origins;
        try {
            // Same rules as app.cors.allowed-origins (no '*', no path or trailing slash).
            origins = CorsProperties.normalize(properties.getAllowedOrigins(), "raincheque.realtime.allowed-origins");
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException(e.getMessage(), e);
        }
        warnIfNotInCorsList(origins);
        return origins.toArray(new String[0]);
    }

    /**
     * The Spring Security CorsFilter checks Origin before the WebSocket handshake does, so an origin
     * missing from app.cors.allowed-origins gets 403 even if it is allowed here.
     */
    private void warnIfNotInCorsList(List<String> origins) {
        List<String> cors = corsAllowedOrigins;
        for (String origin : origins) {
            if (!cors.contains(origin)) {
                log.warn("raincheque.realtime.allowed-origins entry '{}' is not in app.cors.allowed-origins; "
                        + "browsers from that origin will get 403 from the CORS filter", origin);
            }
        }
    }
}
