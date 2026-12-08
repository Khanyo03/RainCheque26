package com.raincheque.security;

import com.raincheque.config.SecurityConfig;
import com.raincheque.exception.GlobalExceptionHandler;
import com.raincheque.realtime.RealtimeConfig;
import com.raincheque.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static com.raincheque.security.RoutingSecurityTest.REJECTED;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Route-level security with default realtime settings: endpoint /ws, SockJS off. */
@WebMvcTest(properties = "app.cors.allowed-origins=http://localhost:5173")
class RoutingSecurityDefaultsTest {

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
    void wsGetIsPermitted() throws Exception {
        mockMvc.perform(get("/ws")).andExpect(status().is(not(REJECTED)));
    }

    @Test
    void postToWsWithoutJwtIsRejected() throws Exception {
        mockMvc.perform(post("/ws")).andExpect(status().is(REJECTED));
    }

    @Test
    void sockJsIsNotPermittedWhenDisabled() throws Exception {
        mockMvc.perform(get("/ws-sockjs/info")).andExpect(status().is(REJECTED));
        mockMvc.perform(post("/ws-sockjs/123/abc/xhr_send")).andExpect(status().is(REJECTED));
    }
}
