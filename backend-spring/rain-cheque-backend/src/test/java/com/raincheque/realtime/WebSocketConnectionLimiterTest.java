package com.raincheque.realtime;

import org.junit.jupiter.api.Test;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.AbstractWebSocketHandler;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WebSocketConnectionLimiterTest {

    private final WebSocketConnectionLimiter limiter = new WebSocketConnectionLimiter(2);
    private final WebSocketHandler handler = limiter.decorate(new AbstractWebSocketHandler() { });

    private boolean handshake(String ip, Map<String, Object> attributes, MockHttpServletResponse raw) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/ws");
        request.setRemoteAddr(ip);
        request.addHeader("X-Forwarded-For", "9.9.9.9");
        return limiter.handshakeInterceptor().beforeHandshake(new ServletServerHttpRequest(request),
                new ServletServerHttpResponse(raw), handler, attributes);
    }

    private WebSocketSession open(String ip) throws Exception {
        Map<String, Object> attributes = new HashMap<>();
        assertThat(handshake(ip, attributes, new MockHttpServletResponse())).isTrue();
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.getAttributes()).thenReturn(attributes);
        handler.afterConnectionEstablished(session);
        return session;
    }

    @Test
    void rejectsHandshakeAt429WhenIpIsFullAndFreesSlotOnClose() throws Exception {
        WebSocketSession first = open("1.1.1.1");
        open("1.1.1.1");
        assertThat(limiter.count("1.1.1.1")).isEqualTo(2);

        MockHttpServletResponse raw = new MockHttpServletResponse();
        assertThat(handshake("1.1.1.1", new HashMap<>(), raw)).isFalse();
        assertThat(raw.getStatus()).isEqualTo(429);
        // Keyed on the remote address, not X-Forwarded-For; other IPs are unaffected.
        open("2.2.2.2");

        handler.afterConnectionClosed(first, CloseStatus.GOING_AWAY);
        assertThat(limiter.count("1.1.1.1")).isEqualTo(1);
        handler.afterConnectionClosed(first, CloseStatus.GOING_AWAY);
        assertThat(limiter.count("1.1.1.1")).as("double close does not double-release").isEqualTo(1);
        open("1.1.1.1");
    }

    @Test
    void handshakeThatNeverEstablishesDoesNotLeakAndRaceLoserIsClosedUncounted() throws Exception {
        assertThat(handshake("1.1.1.1", new HashMap<>(), new MockHttpServletResponse())).isTrue();
        assertThat(limiter.trackedIps()).isZero();

        // Three handshakes pass the check before any session is established.
        Map<String, Object> a1 = new HashMap<>(), a2 = new HashMap<>(), a3 = new HashMap<>();
        handshake("1.1.1.1", a1, new MockHttpServletResponse());
        handshake("1.1.1.1", a2, new MockHttpServletResponse());
        handshake("1.1.1.1", a3, new MockHttpServletResponse());
        WebSocketSession s1 = mock(WebSocketSession.class), s2 = mock(WebSocketSession.class),
                s3 = mock(WebSocketSession.class);
        when(s1.getAttributes()).thenReturn(a1);
        when(s2.getAttributes()).thenReturn(a2);
        when(s3.getAttributes()).thenReturn(a3);
        handler.afterConnectionEstablished(s1);
        handler.afterConnectionEstablished(s2);
        handler.afterConnectionEstablished(s3);
        verify(s3).close(org.mockito.ArgumentMatchers.argThat(
                (CloseStatus s) -> s.getCode() == CloseStatus.POLICY_VIOLATION.getCode()));

        handler.afterConnectionClosed(s3, CloseStatus.POLICY_VIOLATION);
        assertThat(limiter.count("1.1.1.1")).isEqualTo(2);
        handler.afterConnectionClosed(s1, CloseStatus.SERVER_ERROR);
        handler.afterConnectionClosed(s2, CloseStatus.NORMAL);
        assertThat(limiter.trackedIps()).as("entries removed at zero").isZero();
    }
}
