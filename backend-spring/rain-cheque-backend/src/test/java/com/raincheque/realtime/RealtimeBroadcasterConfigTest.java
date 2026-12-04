package com.raincheque.realtime;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.support.ExecutorSubscribableChannel;

import static org.assertj.core.api.Assertions.assertThat;

/** Exactly one RealtimeBroadcaster exists, chosen only by raincheque.realtime.enabled. */
class RealtimeBroadcasterConfigTest {

    // The template stands in for the one @EnableWebSocketMessageBroker provides when realtime is on.
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(RealtimeConfig.class, RealtimeBroadcasterConfig.class)
            .withBean(SimpMessagingTemplate.class,
                    () -> new SimpMessagingTemplate(new ExecutorSubscribableChannel()));

    @Test
    void enabledSelectsStompBroadcaster() {
        runner.withPropertyValues("raincheque.realtime.enabled=true").run(ctx -> {
            assertThat(ctx).hasSingleBean(RealtimeBroadcaster.class);
            assertThat(ctx.getBean(RealtimeBroadcaster.class)).isInstanceOf(StompRealtimeBroadcaster.class);
            assertThat(ctx).doesNotHaveBean(LoggingRealtimeBroadcaster.class);
        });
    }

    @Test
    void disabledSelectsLoggingBroadcaster() {
        runner.withPropertyValues("raincheque.realtime.enabled=false").run(ctx -> {
            assertThat(ctx).hasSingleBean(RealtimeBroadcaster.class);
            assertThat(ctx.getBean(RealtimeBroadcaster.class)).isInstanceOf(LoggingRealtimeBroadcaster.class);
        });
    }

    @Test
    void missingPropertySelectsLoggingBroadcaster() {
        runner.run(ctx -> {
            assertThat(ctx).hasSingleBean(RealtimeBroadcaster.class);
            assertThat(ctx.getBean(RealtimeBroadcaster.class)).isInstanceOf(LoggingRealtimeBroadcaster.class);
        });
    }
}
