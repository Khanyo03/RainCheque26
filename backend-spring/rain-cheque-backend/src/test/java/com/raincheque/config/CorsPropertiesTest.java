package com.raincheque.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

class CorsPropertiesTest {

    @Configuration
    @EnableConfigurationProperties(CorsProperties.class)
    static class Config {
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(Config.class);

    @ParameterizedTest
    @ValueSource(strings = {
            "*",
            "https://*.example.com",
            "https://app.example.com/",
            "https://app.example.com/path",
            "https://app.example.com?x=1",
            "ftp://app.example.com",
            "app.example.com",
            "http://localhost:5173,https://bad.example.com/"
    })
    void invalidOriginsStopStartup(String value) {
        runner.withPropertyValues("app.cors.allowed-origins=" + value)
                .run(ctx -> assertThat(ctx).hasFailed());
    }

    @Test
    void validListIsTrimmedAndBlanksDropped() {
        runner.withPropertyValues("app.cors.allowed-origins= http://localhost:5173 , ,https://app.example.com:8443,")
                .run(ctx -> assertThat(ctx.getBean(CorsProperties.class).getAllowedOrigins())
                        .containsExactly("http://localhost:5173", "https://app.example.com:8443"));
    }

    @Test
    void emptyListAllowedOutsideProd() {
        runner.run(ctx -> assertThat(ctx.getBean(CorsProperties.class).getAllowedOrigins()).isEmpty());
    }

    @Test
    void emptyListRejectedInProd() {
        runner.withPropertyValues("spring.profiles.active=prod")
                .run(ctx -> assertThat(ctx).hasFailed());
    }

    @Test
    void httpNonLocalhostInProdOnlyWarns() {
        runner.withPropertyValues("spring.profiles.active=prod",
                        "app.cors.allowed-origins=http://staging.example.com,https://app.example.com")
                .run(ctx -> assertThat(ctx).hasNotFailed());
    }
}
