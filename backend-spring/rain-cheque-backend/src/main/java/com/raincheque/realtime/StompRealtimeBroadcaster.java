package com.raincheque.realtime;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.converter.MessageConverter;
import org.springframework.messaging.simp.SimpMessagingTemplate;

/**
 * Sends discovery updates to the public STOMP topic through the broker's {@link SimpMessagingTemplate}.
 * The template's converter (Boot's {@code ObjectMapper}) writes the JSON; no mapper is created here.
 *
 * <p>Best-effort: a failed send is logged at WARN and counted, never thrown to the caller.
 * Registered by {@link RealtimeBroadcasterConfig}, not by component scanning.
 */
@Slf4j
public class StompRealtimeBroadcaster implements RealtimeBroadcaster {

    static final String METRIC_NAME = "raincheque.realtime.broadcast";
    /** Payloads above this many bytes are logged at WARN. A typical upsert is about 350 bytes. */
    static final int PAYLOAD_WARN_BYTES = 4 * 1024;

    private final SimpMessagingTemplate template;
    private final String topic;
    private final Counter upsertedSent;
    private final Counter upsertedFailed;
    private final Counter removedSent;
    private final Counter removedFailed;

    public StompRealtimeBroadcaster(SimpMessagingTemplate template, RealtimeProperties properties,
                                    MeterRegistry meterRegistry) {
        this.template = template;
        this.topic = properties.getTopic();
        this.upsertedSent = counter(meterRegistry, "upserted", "sent");
        this.upsertedFailed = counter(meterRegistry, "upserted", "failed");
        this.removedSent = counter(meterRegistry, "removed", "sent");
        this.removedFailed = counter(meterRegistry, "removed", "failed");
    }

    private static Counter counter(MeterRegistry registry, String type, String outcome) {
        return Counter.builder(METRIC_NAME).tag("type", type).tag("outcome", outcome)
                .description("Realtime discovery updates sent to the STOMP topic").register(registry);
    }

    @Override
    public void broadcast(DiscoveryEventUpdate update) {
        boolean upsert = update.type() == DiscoveryUpdateType.EVENT_UPSERTED;
        try {
            warnIfLarge(update);
            template.convertAndSend(topic, update);
            (upsert ? upsertedSent : removedSent).increment();
        } catch (MessagingException e) {
            (upsert ? upsertedFailed : removedFailed).increment();
            log.warn("Realtime broadcast of {} for event {} version {} failed: {}",
                    update.type(), update.eventId(), update.version(), e.toString());
        } catch (RuntimeException e) {
            // Not expected from the template; caught so broadcasting can never break the caller.
            (upsert ? upsertedFailed : removedFailed).increment();
            log.warn("Realtime broadcast of {} for event {} version {} failed unexpectedly: {}",
                    update.type(), update.eventId(), update.version(), e.toString());
        }
    }

    private void warnIfLarge(DiscoveryEventUpdate update) {
        int bytes = payloadBytes(update);
        if (bytes > PAYLOAD_WARN_BYTES) {
            log.warn("Realtime update for event {} version {} is {} bytes (warn limit {}); "
                            + "check that only public summary fields are sent",
                    update.eventId(), update.version(), bytes, PAYLOAD_WARN_BYTES);
        }
    }

    /**
     * Serialised size in bytes using the template's own converter, so it matches the wire payload.
     * Returns -1 when the size cannot be determined; the guard is advisory and never blocks a send.
     */
    int payloadBytes(DiscoveryEventUpdate update) {
        MessageConverter converter = template.getMessageConverter();
        if (converter == null) {
            return -1;
        }
        try {
            Message<?> message = converter.toMessage(update, null);
            if (message != null && message.getPayload() instanceof byte[] bytes) {
                return bytes.length;
            }
            if (message != null && message.getPayload() instanceof String text) {
                return text.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
            }
        } catch (RuntimeException e) {
            // Conversion problems surface from convertAndSend, where they are counted as failures.
            log.debug("Could not measure realtime payload size: {}", e.toString());
        }
        return -1;
    }
}
