package com.raincheque.location;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class LocationPropertiesTest {

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner().withUserConfiguration(LocationConfig.class);

    @Test
    void defaultsApplyWhenNothingConfigured() {
        runner.run(ctx -> {
            LocationProperties p = ctx.getBean(LocationProperties.class);
            assertThat(p.isEnabled()).isFalse();
            assertThat(p.getMaxRadiusKm()).isEqualTo(50);
            assertThat(p.getDefaultLimit()).isEqualTo(100);
            assertThat(p.getMaxLimit()).isEqualTo(200);
            assertThat(p.getMaxBoundsSpanDegrees()).isEqualTo(5.0);
        });
    }

    @Test
    void nonPositiveRadiusFailsStartup() {
        runner.withPropertyValues("raincheque.location.max-radius-km=0")
                .run(ctx -> assertThat(ctx).hasFailed());
    }

    @Test
    void defaultLimitAboveMaxLimitFailsStartup() {
        runner.withPropertyValues(
                        "raincheque.location.default-limit=300",
                        "raincheque.location.max-limit=200")
                .run(ctx -> assertThat(ctx).hasFailed());
    }

    @Test
    void spanAbove360FailsStartup() {
        runner.withPropertyValues("raincheque.location.max-bounds-span-degrees=361")
                .run(ctx -> assertThat(ctx).hasFailed());
    }

    @Test
    void bindsOverrides() {
        runner.withPropertyValues(
                        "raincheque.location.enabled=true",
                        "raincheque.location.max-radius-km=10",
                        "raincheque.location.default-limit=20",
                        "raincheque.location.max-limit=30",
                        "raincheque.location.max-bounds-span-degrees=1.5")
                .run(ctx -> {
                    LocationProperties p = ctx.getBean(LocationProperties.class);
                    assertThat(p.isEnabled()).isTrue();
                    assertThat(p.getMaxRadiusKm()).isEqualTo(10);
                    assertThat(p.getDefaultLimit()).isEqualTo(20);
                    assertThat(p.getMaxLimit()).isEqualTo(30);
                    assertThat(p.getMaxBoundsSpanDegrees()).isEqualTo(1.5);
                });
    }
}
