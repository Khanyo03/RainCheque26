package com.raincheque.messaging;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Polls the outbox and publishes unsent rows to Kafka in id order. Off unless raincheque.kafka.enabled=true. */
@Component
@ConditionalOnProperty(name = "raincheque.kafka.enabled", havingValue = "true")
@Slf4j
public class OutboxRelay {

    private static final int MAX_ERROR_LENGTH = 1000;

    private final OutboxEventRepository repository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final String topic;
    private final long sendTimeoutSeconds;

    public OutboxRelay(OutboxEventRepository repository,
                       KafkaTemplate<String, String> kafkaTemplate,
                       @Value("${raincheque.kafka.topic.lifecycle:raincheque.events.lifecycle.v1}") String topic,
                       @Value("${raincheque.kafka.outbox.send-timeout-seconds:10}") long sendTimeoutSeconds) {
        this.repository = repository;
        this.kafkaTemplate = kafkaTemplate;
        this.topic = topic;
        this.sendTimeoutSeconds = sendTimeoutSeconds;
    }

    @Scheduled(fixedDelayString = "${raincheque.kafka.outbox.poll-interval-ms:1000}")
    public void relay() {
        List<OutboxEvent> batch = repository.findTop100ByPublishedAtIsNullOrderByIdAsc();
        for (OutboxEvent row : batch) {
            try {
                kafkaTemplate.send(topic, String.valueOf(row.getAggregateId()), row.getPayload())
                        .get(sendTimeoutSeconds, TimeUnit.SECONDS);
                row.setPublishedAt(Instant.now());
                row.setLastError(null);
                repository.save(row);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                markFailed(row, e);
                return;
            } catch (Exception e) {
                markFailed(row, e);
                return; // stop the batch to preserve per-event ordering
            }
        }
    }

    private void markFailed(OutboxEvent row, Exception e) {
        row.setAttempts(row.getAttempts() + 1);
        String message = e.getClass().getSimpleName() + ": " + e.getMessage();
        row.setLastError(message.length() > MAX_ERROR_LENGTH ? message.substring(0, MAX_ERROR_LENGTH) : message);
        repository.save(row);
        log.warn("Outbox publish failed for aggregateId={} messageId={} attempts={}",
                row.getAggregateId(), row.getMessageId(), row.getAttempts());
    }
}
