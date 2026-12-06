package com.raincheque.realtime;

import com.raincheque.discovery.DiscoveryService;
import com.raincheque.location.EventLocationChanged;
import com.raincheque.messaging.EventLifecycleType;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.context.ApplicationEventPublisher;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The listener runs after commit, not before it, and not at all on rollback. */
class RealtimeAfterCommitTest {

    static final List<String> LOG = new ArrayList<>();

    @Configuration
    @EnableTransactionManagement
    static class Config {
        @Bean
        PlatformTransactionManager transactionManager() {
            return new DataSourceTransactionManager(
                    new DriverManagerDataSource("jdbc:h2:mem:aftercommit;DB_CLOSE_DELAY=-1", "sa", ""));
        }

        @Bean
        DiscoveryService discoveryService() {
            DiscoveryService d = mock(DiscoveryService.class);
            when(d.findPublishedEvent(anyLong())).thenReturn(Optional.empty());
            return d;
        }

        @Bean
        RealtimeBroadcaster broadcaster() {
            return update -> LOG.add("broadcast");
        }

        @Bean
        RealtimeUpdateListener listener(DiscoveryService d, RealtimeBroadcaster b) {
            return new RealtimeUpdateListener(d, b);
        }
    }

    private static EventLocationChanged change() {
        return new EventLocationChanged(1L, 1L, EventLifecycleType.EVENT_CANCELLED, "CANCELLED", Instant.now());
    }

    @Test
    void listenerRunsAfterCommitAndNotOnRollback() {
        LOG.clear();
        try (AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext(Config.class)) {
            TransactionTemplate tx = new TransactionTemplate(ctx.getBean(PlatformTransactionManager.class));
            ApplicationEventPublisher publisher = ctx;

            tx.executeWithoutResult(status -> {
                publisher.publishEvent(change());
                LOG.add("before-commit");
            });
            assertThat(LOG).containsExactly("before-commit", "broadcast");

            LOG.clear();
            tx.executeWithoutResult(status -> {
                publisher.publishEvent(change());
                status.setRollbackOnly();
            });
            assertThat(LOG).isEmpty();

            // Outside a transaction a transactional listener does not fire (no fallbackExecution).
            publisher.publishEvent(change());
            assertThat(LOG).isEmpty();
        }
    }
}
