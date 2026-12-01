package com.raincheque.location;

import org.apache.kafka.common.TopicPartition;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.ExponentialBackOff;

/** Consumer error handling: bounded retries with backoff, then dead-letter. */
@Configuration
@ConditionalOnExpression("'${raincheque.location.enabled:false}' == 'true' and '${raincheque.kafka.enabled:false}' == 'true'")
public class LocationKafkaConfig {

    static final int MAX_RETRIES = 3;
    static final long INITIAL_INTERVAL_MS = 1000L;

    @Bean
    public DefaultErrorHandler lifecycleErrorHandler(
            KafkaOperations<String, String> template,
            @Value("${raincheque.kafka.topic.lifecycle-dlt:raincheque.events.lifecycle.v1.DLT}") String dltTopic) {
        // The DLT has one partition; let the producer choose instead of mirroring the source partition.
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(template,
                (record, ex) -> new TopicPartition(dltTopic, -1));
        return build(recoverer, INITIAL_INTERVAL_MS);
    }

    static DefaultErrorHandler build(DeadLetterPublishingRecoverer recoverer, long initialIntervalMs) {
        ExponentialBackOff backOff = new ExponentialBackOff(initialIntervalMs, 2.0);
        backOff.setMaxAttempts(MAX_RETRIES);
        DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, backOff);
        handler.addNotRetryableExceptions(InvalidLifecycleMessageException.class, IllegalArgumentException.class);
        return handler;
    }
}
