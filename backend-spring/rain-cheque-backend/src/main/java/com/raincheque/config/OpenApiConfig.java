package com.raincheque.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI metadata. Endpoints are documented at {@code /v3/api-docs} and {@code /swagger-ui.html}
 * (disabled in the prod profile). The {@code bearerAuth} scheme lets secured endpoints be tried in
 * the UI with a JWT; it is not applied globally, so public endpoints stay open.
 */
@Configuration
public class OpenApiConfig {

    public static final String BEARER_AUTH = "bearerAuth";

    @Bean
    public OpenAPI rainChequeOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Rain Cheque API")
                        .version("v1")
                        .description("REST API for the Rain Cheque ticketing platform: events, tickets, "
                                + "payments and map-based event discovery."))
                .components(new Components().addSecuritySchemes(BEARER_AUTH,
                        new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")));
    }
}
