package com.raincheque.location;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.raincheque.observability.CorrelationIdFilter;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class EventLifecycleConsumerTest {

    private static final String JSON = "{\"messageId\":\"7f1c2a8e-3b1d-4c55-9a77-111111111111\",\"eventId\":1,"
            + "\"eventType\":\"EVENT_PUBLISHED\",\"eventVersion\":1,\"schemaVersion\":1}";

    private final EventLocationProjector projector = mock(EventLocationProjector.class);
    private final EventLifecycleConsumer consumer = new EventLifecycleConsumer(projector, new ObjectMapper().findAndRegisterModules());

    @Test
    void correlationHeaderIsInMdcDuringProcessingAndClearedAfter() {
        AtomicReference<String> seen = new AtomicReference<>();
        when(projector.apply(any())).thenAnswer(inv -> {
            seen.set(MDC.get(CorrelationIdFilter.MDC_KEY));
            return null;
        });

        consumer.onMessage(JSON, "corr-abcdef12".getBytes(StandardCharsets.UTF_8));

        assertThat(seen.get()).isEqualTo("corr-abcdef12");
        assertThat(MDC.get(CorrelationIdFilter.MDC_KEY)).isNull();
    }

    @Test
    void unsafeOrMissingHeaderIsNotPutInMdc() {
        AtomicReference<String> seen = new AtomicReference<>("unset");
        when(projector.apply(any())).thenAnswer(inv -> {
            seen.set(MDC.get(CorrelationIdFilter.MDC_KEY));
            return null;
        });

        consumer.onMessage(JSON, "bad\r\nvalue-123".getBytes(StandardCharsets.UTF_8));
        assertThat(seen.get()).isNull();

        seen.set("unset");
        consumer.onMessage(JSON, null);
        assertThat(seen.get()).isNull();
    }
}
