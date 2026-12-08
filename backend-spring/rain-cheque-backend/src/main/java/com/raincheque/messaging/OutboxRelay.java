package com.raincheque.messaging;

import com.raincheque.observability.CorrelationIdFilter;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Polls the outbox and publishes unsent rows to Kafka in id order. Off unless raincheque.kafka.enabled=true. */
@Component
@ConditionalOnProperty(name = "raincheque.kafka.enabled", havingValue = "true")
@Slf4j
public class OutboxRelay {

    private static final int MAX_ERROR_LENGTH = 1000;
    /** Kafka record header carrying the originating request's correlation ID. */
    public static final String CORRELATION_HEADER = "correlationId";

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
                String key = String.valueOf(row.getAggregateId());
                (CorrelationIdFilter.sanitize(row.getCorrelationId()) == null
                        ? kafkaTemplate.send(topic, key, row.getPayload())
                        : kafkaTemplate.send(toRecord(row)))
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

    ProducerRecord<String, String> toRecord(OutboxEvent row) {
        ProducerRecord<String, String> record =
                new ProducerRecord<>(topic, String.valueOf(row.getAggregateId()), row.getPayload());
        String correlationId = CorrelationIdFilter.sanitize(row.getCorrelationId());
        if (correlationId != null) {
            record.headers().add(CORRELATION_HEADER, correlationId.getBytes(StandardCharsets.UTF_8));
        }
        return record;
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
