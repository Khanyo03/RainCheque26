package com.raincheque.location;

import com.raincheque.entity.Event;
import com.raincheque.messaging.EventLifecycleOutboxWriter;
import com.raincheque.messaging.EventLifecycleType;
import com.raincheque.repository.EventRepository;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LocationBackfillRunnerTest {

    private final LocationProperties props = new LocationProperties();
    private final EventLocationRepository locations = mock(EventLocationRepository.class);
    private final EventRepository events = mock(EventRepository.class);
    private final EventLifecycleOutboxWriter writer = mock(EventLifecycleOutboxWriter.class);
    private final TransactionTemplate tx = mock(TransactionTemplate.class);
    private final LocationBackfillRunner runner =
            new LocationBackfillRunner(props, locations, events, writer, tx);

    @SuppressWarnings("unchecked")
    private void runCallbacksDirectly() {
        when(tx.execute(any())).thenAnswer(inv -> ((TransactionCallback<Object>) inv.getArgument(0)).doInTransaction(null));
    }

    @Test
    void enqueuesPublishedEventsWhenProjectionEmpty() {
        runCallbacksDirectly();
        when(locations.count()).thenReturn(0L);
        when(events.findByStatus(eq(Event.EventStatus.PUBLISHED), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(new Event(), new Event())));
        assertThat(runner.run()).isEqualTo(2);
        verify(writer, times(2)).record(any(Event.class), eq(EventLifecycleType.EVENT_PUBLISHED));
    }

    @Test
    void skipsWhenProjectionHasRows() {
        when(locations.count()).thenReturn(5L);
        assertThat(runner.run()).isZero();
        verify(writer, never()).record(any(), any());
    }

    @Test
    void disabledFlagAndFailuresDoNotThrow() {
        props.setBackfillOnStartup(false);
        runner.onReady();
        verify(locations, never()).count();

        props.setBackfillOnStartup(true);
        when(locations.count()).thenThrow(new IllegalStateException("db down"));
        runner.onReady();
    }
}
