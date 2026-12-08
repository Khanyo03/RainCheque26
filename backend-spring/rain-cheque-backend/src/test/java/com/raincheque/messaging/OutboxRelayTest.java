package com.raincheque.messaging;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SuppressWarnings("unchecked")
class OutboxRelayTest {

    private static final String TOPIC = "test.topic";

    private OutboxEventRepository repository;
    private KafkaTemplate<String, String> kafkaTemplate;
    private OutboxRelay relay;

    @BeforeEach
    void setUp() {
        repository = mock(OutboxEventRepository.class);
        kafkaTemplate = mock(KafkaTemplate.class);
        relay = new OutboxRelay(repository, kafkaTemplate, TOPIC, 2L);
    }

    private static OutboxEvent row(long id, long aggregateId, String payload) {
        OutboxEvent r = new OutboxEvent();
        r.setId(id);
        r.setAggregateId(aggregateId);
        r.setMessageId(UUID.randomUUID());
        r.setPayload(payload);
        return r;
    }

    private static CompletableFuture<SendResult<String, String>> ok() {
        return CompletableFuture.completedFuture(mock(SendResult.class));
    }

    private static CompletableFuture<SendResult<String, String>> failed(String message) {
        return CompletableFuture.failedFuture(new RuntimeException(message));
    }

    @Test
    void correlationIdIsSentAsRecordHeader() {
        OutboxEvent r = row(1, 42, "p1");
        r.setCorrelationId("req-12345678");
        when(repository.findTop100ByPublishedAtIsNullOrderByIdAsc()).thenReturn(List.of(r));
        when(kafkaTemplate.send(any(org.apache.kafka.clients.producer.ProducerRecord.class))).thenReturn(ok());

        relay.relay();

        org.mockito.ArgumentCaptor<org.apache.kafka.clients.producer.ProducerRecord<String, String>> captor =
                org.mockito.ArgumentCaptor.forClass(org.apache.kafka.clients.producer.ProducerRecord.class);
        verify(kafkaTemplate).send(captor.capture());
        var record = captor.getValue();
        assertThat(record.topic()).isEqualTo(TOPIC);
        assertThat(record.key()).isEqualTo("42");
        assertThat(record.value()).isEqualTo("p1");
        assertThat(new String(record.headers().lastHeader(OutboxRelay.CORRELATION_HEADER).value(),
                java.nio.charset.StandardCharsets.UTF_8)).isEqualTo("req-12345678");
        assertThat(r.getPublishedAt()).isNotNull();
    }

    @Test
    void rowWithoutCorrelationIdHasNoHeader() {
        OutboxEvent r = row(1, 42, "p1");
        assertThat(relay.toRecord(r).headers().lastHeader(OutboxRelay.CORRELATION_HEADER)).isNull();
    }

    @Test
    void successSendsKeyedByAggregateIdAndMarksPublished() {
        OutboxEvent r = row(1, 42, "{\"a\":1}");
        r.setLastError("old");
        when(repository.findTop100ByPublishedAtIsNullOrderByIdAsc()).thenReturn(List.of(r));
        when(kafkaTemplate.send(TOPIC, "42", "{\"a\":1}")).thenReturn(ok());

        relay.relay();

        verify(kafkaTemplate).send(TOPIC, "42", "{\"a\":1}");
        assertThat(r.getPublishedAt()).isNotNull();
        assertThat(r.getLastError()).isNull();
        verify(repository).save(r);
    }

    @Test
    void sendsRowsInIdOrder() {
        OutboxEvent r1 = row(1, 10, "p1");
        OutboxEvent r2 = row(2, 11, "p2");
        OutboxEvent r3 = row(3, 10, "p3");
        when(repository.findTop100ByPublishedAtIsNullOrderByIdAsc()).thenReturn(List.of(r1, r2, r3));
        when(kafkaTemplate.send(anyString(), anyString(), anyString())).thenReturn(ok());

        relay.relay();

        InOrder order = inOrder(kafkaTemplate);
        order.verify(kafkaTemplate).send(TOPIC, "10", "p1");
        order.verify(kafkaTemplate).send(TOPIC, "11", "p2");
        order.verify(kafkaTemplate).send(TOPIC, "10", "p3");
    }

    @Test
    void failureStopsBatchAndRecordsError() {
        OutboxEvent r1 = row(1, 10, "p1");
        OutboxEvent r2 = row(2, 11, "p2");
        OutboxEvent r3 = row(3, 12, "p3");
        when(repository.findTop100ByPublishedAtIsNullOrderByIdAsc()).thenReturn(List.of(r1, r2, r3));
        when(kafkaTemplate.send(TOPIC, "10", "p1")).thenReturn(ok());
        when(kafkaTemplate.send(TOPIC, "11", "p2")).thenReturn(failed("broker down"));

        relay.relay();

        assertThat(r1.getPublishedAt()).isNotNull();
        assertThat(r2.getPublishedAt()).isNull();
        assertThat(r2.getAttempts()).isEqualTo(1);
        assertThat(r2.getLastError()).contains("broker down");
        assertThat(r3.getAttempts()).isZero();
        verify(kafkaTemplate, never()).send(eq(TOPIC), eq("12"), any());
        verify(repository).save(r1);
        verify(repository).save(r2);
        verify(repository, never()).save(r3);
    }

    @Test
    void synchronousSendExceptionIsTreatedAsFailure() {
        OutboxEvent r1 = row(1, 10, "p1");
        OutboxEvent r2 = row(2, 11, "p2");
        when(repository.findTop100ByPublishedAtIsNullOrderByIdAsc()).thenReturn(List.of(r1, r2));
        when(kafkaTemplate.send(TOPIC, "10", "p1")).thenThrow(new IllegalStateException("producer closed"));

        relay.relay();

        assertThat(r1.getAttempts()).isEqualTo(1);
        assertThat(r1.getLastError()).contains("producer closed");
        verify(kafkaTemplate, never()).send(TOPIC, "11", "p2");
    }

    @Test
    void lastErrorIsTruncatedTo1000Characters() {
        OutboxEvent r = row(1, 10, "p1");
        when(repository.findTop100ByPublishedAtIsNullOrderByIdAsc()).thenReturn(List.of(r));
        when(kafkaTemplate.send(TOPIC, "10", "p1")).thenReturn(failed("x".repeat(5000)));

        relay.relay();

        assertThat(r.getLastError()).hasSize(1000);
        assertThat(r.getAttempts()).isEqualTo(1);
    }

    @Test
    void attemptsAccumulateAcrossPolls() {
        OutboxEvent r = row(1, 10, "p1");
        when(repository.findTop100ByPublishedAtIsNullOrderByIdAsc()).thenReturn(List.of(r));
        when(kafkaTemplate.send(TOPIC, "10", "p1")).thenReturn(failed("down"));

        relay.relay();
        relay.relay();

        assertThat(r.getAttempts()).isEqualTo(2);
    }
}
