package com.raincheque.observability;

import com.raincheque.RainChequeBackendApplication;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Correlation header on error responses, health probes and ADMIN-only metrics endpoints. */
@SpringBootTest(classes = RainChequeBackendApplication.class, properties = {
        "raincheque.ratelimit.discovery.enabled=true",
        "raincheque.ratelimit.discovery.requests-per-minute=1"
})
@AutoConfigureMockMvc
@AutoConfigureObservability(tracing = false)
@ActiveProfiles("test")
class ObservabilityIntegrationTest {

    private static final String ID = "[A-Za-z0-9-]{8,64}";

    @MockitoBean private JavaMailSender javaMailSender;
    @Autowired private MockMvc mockMvc;

    @Test
    void correlationHeaderOn401And404And429() throws Exception {
        mockMvc.perform(get("/api/v1/tickets"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(CorrelationIdFilter.HEADER, matchesPattern(ID)));

        mockMvc.perform(get("/api/v1/events/987654321").header(CorrelationIdFilter.HEADER, "client-id-0001"))
                .andExpect(status().isNotFound())
                .andExpect(header().string(CorrelationIdFilter.HEADER, "client-id-0001"));

        String discovery = "/api/v1/discovery/events/nearby?lat=-26.2&lng=28.0&radiusKm=5";
        mockMvc.perform(get(discovery));
        mockMvc.perform(get(discovery).header(CorrelationIdFilter.HEADER, "bad\r\nid"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(CorrelationIdFilter.HEADER, matchesPattern(ID)));
    }

    @Test
    void healthIsPublicWithoutDetails() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components").doesNotExist());
        mockMvc.perform(get("/actuator/health/readiness")).andExpect(status().isOk());
        mockMvc.perform(get("/actuator/health/liveness")).andExpect(status().isOk());
    }

    @Test
    void adminSeesHealthComponents() throws Exception {
        mockMvc.perform(get("/actuator/health/readiness").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components.db.status").value("UP"));
    }

    @Test
    void prometheusIsAdminOnly() throws Exception {
        mockMvc.perform(get("/actuator/health"));
        mockMvc.perform(get("/actuator/prometheus")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/actuator/prometheus").with(user("u").roles("USER"))).andExpect(status().isForbidden());
        mockMvc.perform(get("/actuator/prometheus").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("http_server_requests")))
                .andExpect(content().string(containsString("application=\"rain-cheque-backend\"")));
    }

    @Test
    void metricsIsAdminOnly() throws Exception {
        mockMvc.perform(get("/actuator/metrics")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/actuator/metrics").with(user("u").roles("USER"))).andExpect(status().isForbidden());
        mockMvc.perform(get("/actuator/metrics").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.names").isArray());
    }
}
