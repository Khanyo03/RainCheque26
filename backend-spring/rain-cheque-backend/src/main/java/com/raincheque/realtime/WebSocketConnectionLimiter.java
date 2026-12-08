package com.raincheque.realtime;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.WebSocketHandlerDecorator;
import org.springframework.web.socket.server.HandshakeInterceptor;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Caps concurrent WebSocket sessions per client IP.
 *
 * <p>Two parts:
 * <ul>
 *   <li>{@link #handshakeInterceptor()}: records the client IP (servlet remote address, so the same
 *       proxy handling as the REST rate limiter) in the session attributes, and rejects the upgrade
 *       with HTTP 429 when the IP already has {@code max} open sessions. This check does not reserve a
 *       slot, so a handshake that fails later cannot leak a count.</li>
 *   <li>{@link #decorate(WebSocketHandler)}: takes the slot when the session is established and frees
 *       it in {@code afterConnectionClosed}, which Spring calls for every established session, normal or
 *       abnormal. If concurrent handshakes raced past the check, the extra session is closed with
 *       POLICY_VIOLATION and never counted.</li>
 * </ul>
 * Entries are removed when an IP's count reaches zero, so memory is bounded by open sessions.
 */
public class WebSocketConnectionLimiter {

    static final String IP_ATTRIBUTE = WebSocketConnectionLimiter.class.getName() + ".ip";
    static final String COUNTED_ATTRIBUTE = WebSocketConnectionLimiter.class.getName() + ".counted";
    static final String REJECTED_ATTRIBUTE = WebSocketConnectionLimiter.class.getName() + ".rejected";

    private final int maxPerIp;
    private final Map<String, Integer> counts = new ConcurrentHashMap<>();

    public WebSocketConnectionLimiter(int maxPerIp) {
        if (maxPerIp < 1) {
            throw new IllegalStateException("raincheque.ratelimit.websocket.max-connections-per-ip must be at least 1");
        }
        this.maxPerIp = maxPerIp;
    }

    /** Takes a slot for the IP if one is free. */
    boolean tryAcquire(String ip) {
        boolean[] acquired = {false};
        counts.compute(ip, (k, n) -> {
            int current = n == null ? 0 : n;
            if (current >= maxPerIp) {
                return n;
            }
            acquired[0] = true;
            return current + 1;
        });
        return acquired[0];
    }

    void release(String ip) {
        counts.computeIfPresent(ip, (k, n) -> n <= 1 ? null : n - 1);
    }

    boolean hasCapacity(String ip) {
        return counts.getOrDefault(ip, 0) < maxPerIp;
    }

    int count(String ip) {
        return counts.getOrDefault(ip, 0);
    }

    int trackedIps() {
        return counts.size();
    }

    public HandshakeInterceptor handshakeInterceptor() {
        return new HandshakeInterceptor() {
            @Override
            public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                           WebSocketHandler wsHandler, Map<String, Object> attributes) {
                String ip = clientIp(request);
                if (!hasCapacity(ip)) {
                    response.setStatusCode(HttpStatus.TOO_MANY_REQUESTS);
                    return false;
                }
                attributes.put(IP_ATTRIBUTE, ip);
                return true;
            }

            @Override
            public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                       WebSocketHandler wsHandler, Exception exception) {
                // Nothing reserved before the session exists.
            }
        };
    }

    public WebSocketHandler decorate(WebSocketHandler handler) {
        return new WebSocketHandlerDecorator(handler) {
            @Override
            public void afterConnectionEstablished(WebSocketSession session) throws Exception {
                Object ip = session.getAttributes().get(IP_ATTRIBUTE);
                if (ip instanceof String key) {
                    if (!tryAcquire(key)) {
                        session.getAttributes().put(REJECTED_ATTRIBUTE, Boolean.TRUE);
                        session.close(CloseStatus.POLICY_VIOLATION.withReason("Too many connections"));
                        return;
                    }
                    session.getAttributes().put(COUNTED_ATTRIBUTE, Boolean.TRUE);
                }
                super.afterConnectionEstablished(session);
            }

            @Override
            public void afterConnectionClosed(WebSocketSession session, CloseStatus closeStatus) throws Exception {
                try {
                    if (session.getAttributes().remove(COUNTED_ATTRIBUTE) != null) {
                        release((String) session.getAttributes().get(IP_ATTRIBUTE));
                    }
                } finally {
                    // A rejected session never reached the delegate, so it is not told about the close.
                    if (session.getAttributes().get(REJECTED_ATTRIBUTE) == null) {
                        super.afterConnectionClosed(session, closeStatus);
                    }
                }
            }
        };
    }

    static String clientIp(ServerHttpRequest request) {
        if (request instanceof ServletServerHttpRequest servlet) {
            HttpServletRequest raw = servlet.getServletRequest();
            return raw.getRemoteAddr();
        }
        var address = request.getRemoteAddress();
        return address == null || address.getAddress() == null ? "unknown" : address.getAddress().getHostAddress();
    }
}
