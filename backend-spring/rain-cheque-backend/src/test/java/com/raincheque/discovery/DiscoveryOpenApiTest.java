package com.raincheque.discovery;

import com.raincheque.config.OpenApiConfig;
import com.raincheque.config.SecurityConfig;
import com.raincheque.exception.GlobalExceptionHandler;
import com.raincheque.repository.UserRepository;
import com.raincheque.security.CustomUserDetailsService;
import com.raincheque.security.JwtAuthenticationFilter;
import com.raincheque.security.JwtService;
import com.raincheque.security.RateLimitFilter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.anyOf;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * OpenAPI contract for the discovery endpoints, served by springdoc from a controller slice with the
 * real SecurityConfig. A slice is used because the full context needs Postgres when location is
 * enabled. Fetching the docs with no JWT also proves the docs paths are public.
 */
@WebMvcTest(properties = {
        "raincheque.location.enabled=true",
        "app.cors.allowed-origins=http://localhost:5173"
})
class DiscoveryOpenApiTest {

    @Configuration
    @Import({DiscoveryController.class, GlobalExceptionHandler.class, SecurityConfig.class,
            JwtAuthenticationFilter.class, RateLimitFilter.class, OpenApiConfig.class,
            com.raincheque.realtime.RealtimeConfig.class})
    @ImportAutoConfiguration({
            org.springdoc.core.configuration.SpringDocConfiguration.class,
            org.springdoc.core.properties.SpringDocConfigProperties.class,
            org.springdoc.webmvc.core.configuration.SpringDocWebMvcConfiguration.class,
            org.springdoc.webmvc.core.configuration.MultipleOpenApiSupportConfiguration.class})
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
    void apiDocsArePublicAndNotAuthRejected() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk());
    }

    @Test
    void apiDocsDoNotReturn401Or403() throws Exception {
        int code = mockMvc.perform(get("/v3/api-docs")).andReturn().getResponse().getStatus();
        org.hamcrest.MatcherAssert.assertThat(code, org.hamcrest.Matchers.not(anyOf(is(401), is(403))));
    }

    @Test
    void documentsInfoAndBearerScheme() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(jsonPath("$.info.title").value("Rain Cheque API"))
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.type").value("http"))
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.scheme").value("bearer"))
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.bearerFormat").value("JWT"));
    }

    @Test
    void documentsThreeDiscoveryPaths() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(jsonPath("$.paths['/api/v1/discovery/events'].get").exists())
                .andExpect(jsonPath("$.paths['/api/v1/discovery/events/nearby'].get").exists())
                .andExpect(jsonPath("$.paths['/api/v1/discovery/events/{eventId}'].get").exists());
    }

    @Test
    void documentsParametersAndResponses() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(jsonPath("$.paths['/api/v1/discovery/events/nearby'].get.parameters[*].name")
                        .value(hasItems("latitude", "longitude", "radiusMeters", "from", "to", "category", "limit")))
                .andExpect(jsonPath("$.paths['/api/v1/discovery/events'].get.parameters[*].name")
                        .value(hasItems("north", "south", "east", "west", "limit")))
                .andExpect(jsonPath("$.paths['/api/v1/discovery/events'].get.responses['200']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/discovery/events'].get.responses['400']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/discovery/events/nearby'].get.responses['400']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/discovery/events/{eventId}'].get.responses['200']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/discovery/events/{eventId}'].get.responses['404']"
                        + ".content['application/json'].examples['Not found'].value.message").value("Event not found"))
                .andExpect(jsonPath("$.paths['/api/v1/discovery/events/nearby'].get.responses['400']"
                        + ".content['application/json'].schema['$ref']").value("#/components/schemas/ErrorResponse"));
    }

    @Test
    void documentsErrorAndSearchSchemas() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(jsonPath("$.components.schemas.ErrorResponse").exists())
                .andExpect(jsonPath("$.components.schemas.DiscoverySearchResponse.properties.truncated").exists())
                .andExpect(jsonPath("$.components.schemas.DiscoveryEventSummary.properties.minPrice").exists());
    }

    @Test
    void discoveryOperationsAreTaggedAndPublic() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(jsonPath("$.paths['/api/v1/discovery/events'].get.tags[0]").value("Discovery"))
                // No global or per-operation security requirement: bearerAuth is defined but not applied
                .andExpect(jsonPath("$.security").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/v1/discovery/events'].get.security").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/v1/discovery/events/nearby'].get.security").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/v1/discovery/events/{eventId}'].get.security").doesNotExist());
    }
}
