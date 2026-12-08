package com.raincheque.discovery;

import com.raincheque.config.SecurityConfig;
import com.raincheque.exception.GlobalExceptionHandler;
import com.raincheque.repository.UserRepository;
import com.raincheque.security.CustomUserDetailsService;
import com.raincheque.security.JwtAuthenticationFilter;
import com.raincheque.security.JwtService;
import com.raincheque.security.RateLimitFilter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Real SecurityConfig and filters; only the discovery service and JWT collaborators are mocked. */
@WebMvcTest(properties = {
        "raincheque.location.enabled=true",
        "app.cors.allowed-origins=http://localhost:5173"
})
class DiscoveryControllerSecurityTest {

    @Configuration
    @Import({DiscoveryController.class, GlobalExceptionHandler.class, SecurityConfig.class,
            JwtAuthenticationFilter.class, RateLimitFilter.class,
            com.raincheque.realtime.RealtimeConfig.class})
    static class Config {
    }

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private DiscoveryService discoveryService;
    @MockitoBean
    private JwtService jwtService;
    @MockitoBean
    private UserRepository userRepository;
    @MockitoBean
    private CustomUserDetailsService userDetailsService;

    @Test
    void getWithoutJwtIsPublic() throws Exception {
        when(discoveryService.searchBounds(any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new DiscoverySearchResponse(List.of(), 0, 100, false));
        mockMvc.perform(get("/api/v1/discovery/events")).andExpect(status().isOk());
    }

    @Test
    void nearbyGetWithoutJwtIsPublic() throws Exception {
        when(discoveryService.searchNearby(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new DiscoverySearchResponse(List.of(), 0, 100, false));
        mockMvc.perform(get("/api/v1/discovery/events/nearby")
                        .param("latitude", "-26.2").param("longitude", "28.04").param("radiusMeters", "1000"))
                .andExpect(status().isOk());
    }

    @Test
    void eventByIdGetWithoutJwtIsPublic() throws Exception {
        when(discoveryService.findPublishedEvent(5L)).thenReturn(java.util.Optional.empty());
        mockMvc.perform(get("/api/v1/discovery/events/5")).andExpect(status().isNotFound());
    }

    @Test
    void postWithoutJwtIsRejected() throws Exception {
        mockMvc.perform(post("/api/v1/discovery/events"))
                .andExpect(status().is(org.hamcrest.Matchers.anyOf(
                        org.hamcrest.Matchers.is(401), org.hamcrest.Matchers.is(403))));
    }

    @Test
    void putWithoutJwtIsRejected() throws Exception {
        mockMvc.perform(put("/api/v1/discovery/events"))
                .andExpect(status().is(org.hamcrest.Matchers.anyOf(
                        org.hamcrest.Matchers.is(401), org.hamcrest.Matchers.is(403))));
    }

    @Test
    void patchWithoutJwtIsRejected() throws Exception {
        mockMvc.perform(patch("/api/v1/discovery/events"))
                .andExpect(status().is(org.hamcrest.Matchers.anyOf(
                        org.hamcrest.Matchers.is(401), org.hamcrest.Matchers.is(403))));
    }

    @Test
    void garbageBearerTokenOnPublicGetStillReturns200() throws Exception {
        when(jwtService.extractUsername("xxx")).thenThrow(new RuntimeException("malformed JWT"));
        when(discoveryService.searchBounds(any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new DiscoverySearchResponse(List.of(), 0, 100, false));
        mockMvc.perform(get("/api/v1/discovery/events").header("Authorization", "Bearer xxx"))
                .andExpect(status().isOk());
    }

    @Test
    void preflightFromAllowedOriginReturnsAllowOriginHeader() throws Exception {
        mockMvc.perform(options("/api/v1/discovery/events")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"));
    }

    @Test
    void preflightFromDisallowedOriginGetsNoAllowOriginHeader() throws Exception {
        mockMvc.perform(options("/api/v1/discovery/events")
                        .header("Origin", "https://evil.example")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test
    void preflightReturnsAllowedMethodsAndRequestedHeaders() throws Exception {
        mockMvc.perform(options("/api/v1/discovery/events")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "authorization, content-type, x-correlation-id"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"))
                .andExpect(header().string("Access-Control-Allow-Methods",
                        org.hamcrest.Matchers.allOf(
                                org.hamcrest.Matchers.containsString("GET"),
                                org.hamcrest.Matchers.containsString("POST"),
                                org.hamcrest.Matchers.containsString("PATCH"),
                                org.hamcrest.Matchers.containsString("DELETE"))))
                .andExpect(header().string("Access-Control-Allow-Headers",
                        org.hamcrest.Matchers.allOf(
                                org.hamcrest.Matchers.containsStringIgnoringCase("authorization"),
                                org.hamcrest.Matchers.containsStringIgnoringCase("content-type"),
                                org.hamcrest.Matchers.containsStringIgnoringCase("x-correlation-id"))))
                .andExpect(header().doesNotExist("Access-Control-Allow-Credentials"));
    }

    @Test
    void preflightWithHeaderOutsideListIsRejected() throws Exception {
        mockMvc.perform(options("/api/v1/discovery/events")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "GET")
                        .header("Access-Control-Request-Headers", "x-evil-header"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test
    void actualGetFromAllowedOriginGetsAllowOriginAndExposedHeaders() throws Exception {
        when(discoveryService.searchBounds(any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new DiscoverySearchResponse(List.of(), 0, 100, false));
        mockMvc.perform(get("/api/v1/discovery/events").header("Origin", "http://localhost:5173"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"))
                .andExpect(header().string("Access-Control-Expose-Headers",
                        org.hamcrest.Matchers.allOf(
                                org.hamcrest.Matchers.containsString("Content-Disposition"),
                                org.hamcrest.Matchers.containsString("X-Correlation-Id"))));
    }

    @Test
    void actualGetFromDisallowedOriginIsRejected() throws Exception {
        mockMvc.perform(get("/api/v1/discovery/events").header("Origin", "https://evil.example"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test
    void responsesNeverSetCookies() throws Exception {
        when(discoveryService.searchBounds(any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new DiscoverySearchResponse(List.of(), 0, 100, false));
        mockMvc.perform(get("/api/v1/discovery/events"))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Set-Cookie"));
    }

    @Test
    void deleteWithoutJwtIsRejected() throws Exception {
        mockMvc.perform(delete("/api/v1/discovery/events"))
                .andExpect(status().is(org.hamcrest.Matchers.anyOf(
                        org.hamcrest.Matchers.is(401), org.hamcrest.Matchers.is(403))));
    }
}
