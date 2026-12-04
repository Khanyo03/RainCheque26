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
    /** STOMP/SockJS endpoint path. */
    @NotBlank
    @Pattern(regexp = "/[^\\s]*", message = "endpoint must start with '/'")
    private String endpoint = "/ws";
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
}
