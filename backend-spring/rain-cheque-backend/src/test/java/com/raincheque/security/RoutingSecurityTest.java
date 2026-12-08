package com.raincheque.security;

import com.raincheque.config.SecurityConfig;
import com.raincheque.exception.GlobalExceptionHandler;
import com.raincheque.realtime.RealtimeConfig;
import com.raincheque.repository.UserRepository;
import org.hamcrest.Matcher;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.anyOf;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Route-level security with a custom realtime endpoint and SockJS enabled. No WebSocket handler is
 * loaded (realtime disabled), so a permitted path reaches the dispatcher and is not 401/403.
 */
@WebMvcTest(properties = {
        "raincheque.realtime.endpoint=/live",
        "raincheque.realtime.sockjs-enabled=true",
        "app.cors.allowed-origins=http://localhost:5173"
})
class RoutingSecurityTest {

    static final Matcher<Integer> REJECTED = anyOf(is(401), is(403));

    @Configuration
    @Import({GlobalExceptionHandler.class, SecurityConfig.class, JwtAuthenticationFilter.class,
            RateLimitFilter.class, RealtimeConfig.class})
    static class Config {
    }

    @Autowired private MockMvc mockMvc;

    @MockitoBean private JwtService jwtService;
    @MockitoBean private UserRepository userRepository;
    @MockitoBean private CustomUserDetailsService userDetailsService;

    @Test
    void customEndpointHandshakeIsPermitted() throws Exception {
        mockMvc.perform(get("/live")).andExpect(status().is(not(REJECTED)));
    }

    @Test
    void defaultWsPathIsNoLongerPermitted() throws Exception {
        mockMvc.perform(get("/ws")).andExpect(status().is(REJECTED));
        mockMvc.perform(get("/ws-sockjs/info")).andExpect(status().is(REJECTED));
    }

    @Test
    void postToNativeEndpointWithoutJwtIsRejected() throws Exception {
        mockMvc.perform(post("/live")).andExpect(status().is(REJECTED));
    }

    @Test
    void sockJsPathsIncludingPostTransportsArePermittedWhenEnabled() throws Exception {
        mockMvc.perform(get("/live-sockjs/info")).andExpect(status().is(not(REJECTED)));
        mockMvc.perform(post("/live-sockjs/123/abc/xhr_send")).andExpect(status().is(not(REJECTED)));
    }

    @Test
    void protectedRoutesStillNeedAuthentication() throws Exception {
        mockMvc.perform(get("/api/v1/admin/events")).andExpect(status().is(REJECTED));
        mockMvc.perform(get("/api/v1/payments/1")).andExpect(status().is(REJECTED));
        mockMvc.perform(post("/api/v1/payments/1/refund")).andExpect(status().is(REJECTED));
    }
}
