package com.raincheque.realtime;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class RealtimePropertiesTest {

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner().withUserConfiguration(RealtimeConfig.class);

    @Test
    void defaultsApplyWhenNothingConfigured() {
        runner.run(ctx -> {
            RealtimeProperties p = ctx.getBean(RealtimeProperties.class);
            assertThat(p.isEnabled()).isFalse();
            assertThat(p.getEndpoint()).isEqualTo("/ws");
            assertThat(p.getTopic()).isEqualTo("/topic/discovery/events");
            assertThat(p.getAllowedOrigins()).isEmpty();
            assertThat(p.getHeartbeatMs()).isEqualTo(10000);
        });
    }

    @Test
    void bindsOverridesIncludingOriginList() {
        runner.withPropertyValues(
                        "raincheque.realtime.enabled=true",
                        "raincheque.realtime.endpoint=/live",
                        "raincheque.realtime.topic=/topic/x/y",
                        "raincheque.realtime.allowed-origins=http://a.test,http://b.test",
                        "raincheque.realtime.heartbeat-ms=5000")
                .run(ctx -> {
                    RealtimeProperties p = ctx.getBean(RealtimeProperties.class);
                    assertThat(p.isEnabled()).isTrue();
                    assertThat(p.getEndpoint()).isEqualTo("/live");
                    assertThat(p.getTopic()).isEqualTo("/topic/x/y");
                    assertThat(p.getAllowedOrigins()).containsExactly("http://a.test", "http://b.test");
                    assertThat(p.getHeartbeatMs()).isEqualTo(5000);
                });
    }

    @Test
    void reusesRestCorsOriginsThroughPlaceholder() {
        runner.withPropertyValues(
                        "app.cors.allowed-origins=http://localhost:5173,http://localhost:3000",
                        "raincheque.realtime.allowed-origins=${app.cors.allowed-origins}")
                .run(ctx -> assertThat(ctx.getBean(RealtimeProperties.class).getAllowedOrigins())
                        .containsExactly("http://localhost:5173", "http://localhost:3000"));
    }

    @Test
    void invalidValuesFailStartup() {
        runner.withPropertyValues("raincheque.realtime.heartbeat-ms=0")
                .run(ctx -> assertThat(ctx).hasFailed());
        runner.withPropertyValues("raincheque.realtime.topic=/queue/x")
                .run(ctx -> assertThat(ctx).hasFailed());
        runner.withPropertyValues("raincheque.realtime.endpoint=ws")
                .run(ctx -> assertThat(ctx).hasFailed());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {
            "/", "/ws/", "/ws/**", "/*", "/ws*", "/{x}", "/a//b", "/ws socket",
            "/api", "/api/ws", "/api/v1/discovery"})
    void endpointsUnsafeForSecurityPermitsFailStartup(String endpoint) {
        runner.withPropertyValues("raincheque.realtime.endpoint=" + endpoint)
                .run(ctx -> assertThat(ctx).hasFailed());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"/ws", "/live", "/rt/v1.socket", "/apix"})
    void literalEndpointsOutsideApiAreAccepted(String endpoint) {
        runner.withPropertyValues("raincheque.realtime.endpoint=" + endpoint)
                .run(ctx -> assertThat(ctx.getBean(RealtimeProperties.class).getEndpoint()).isEqualTo(endpoint));
    }

    @Test
    void sockJsIsOffByDefault() {
        runner.run(ctx -> assertThat(ctx.getBean(RealtimeProperties.class).isSockjsEnabled()).isFalse());
        runner.withPropertyValues("raincheque.realtime.sockjs-enabled=true")
                .run(ctx -> assertThat(ctx.getBean(RealtimeProperties.class).isSockjsEnabled()).isTrue());
    }
}
