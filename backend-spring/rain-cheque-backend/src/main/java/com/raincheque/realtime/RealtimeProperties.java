package com.raincheque.realtime;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.ArrayList;
import java.util.List;

/** Configuration for the real-time discovery module. Validated at startup. */
@Getter
@Setter
@Validated
@ConfigurationProperties(prefix = "raincheque.realtime")
public class RealtimeProperties {

    /** Master switch; WebSocket beans only load when true. */
    private boolean enabled = false;
    /**
     * Native WebSocket endpoint path. SecurityConfig derives its public permit rules from this value,
     * so it must be a literal path: starts with '/', one or more segments of [A-Za-z0-9._~-], no
     * wildcards or template variables, no trailing '/', and not under /api.
     */
    @NotBlank
    @Pattern(regexp = "(/[A-Za-z0-9._~-]+)+",
            message = "endpoint must start with '/' and contain only literal path segments (no wildcards)")
    private String endpoint = "/ws";
    /**
     * Also register a SockJS endpoint at {@code <endpoint>-sockjs}. Off by default: the frontend uses
     * native WebSocket only, and SockJS adds public POST transports.
     */
    private boolean sockjsEnabled = false;
    /** Broker destination clients subscribe to. */
    @NotBlank
    @Pattern(regexp = "/topic/[^\\s]+", message = "topic must start with '/topic/'")
    private String topic = "/topic/discovery/events";
    /**
     * Allowed browser origins for the WebSocket handshake. application.yml sets this to
     * {@code app.cors.allowed-origins}; the class default is empty (no cross-origin access).
     */
    private List<String> allowedOrigins = new ArrayList<>();
    /** STOMP heartbeat interval in milliseconds, both directions. */
    @Positive
    private long heartbeatMs = 10000;

    /** The endpoint must not shadow or be shadowed by REST routes. */
    @jakarta.validation.constraints.AssertTrue(message = "endpoint must not be /api or under /api/")
    public boolean isEndpointOutsideApi() {
        return endpoint == null || !(endpoint.equals("/api") || endpoint.startsWith("/api/"));
    }

    /** Path of the optional SockJS endpoint. */
    public String sockJsEndpoint() {
        return endpoint + "-sockjs";
    }
}
