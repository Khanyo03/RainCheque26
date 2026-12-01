package com.raincheque.location;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.raincheque.messaging.EventLifecycleMessage;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** Consumes lifecycle messages and applies them to the location projection. */
@Component
@ConditionalOnExpression("'${raincheque.location.enabled:false}' == 'true' and '${raincheque.kafka.enabled:false}' == 'true'")
public class EventLifecycleConsumer {

    public static final String GROUP_ID = "raincheque-location-projection";

    private final EventLocationProjector projector;
    private final ObjectMapper objectMapper;

    public EventLifecycleConsumer(EventLocationProjector projector, ObjectMapper objectMapper) {
        this.projector = projector;
        this.objectMapper = objectMapper.copy()
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    }

    @KafkaListener(topics = "${raincheque.kafka.topic.lifecycle:raincheque.events.lifecycle.v1}",
            groupId = GROUP_ID)
    public void onMessage(String value) {
        projector.apply(parse(value));
    }

    EventLifecycleMessage parse(String value) {
        if (value == null) {
            throw new InvalidLifecycleMessageException("Lifecycle record has no value", null);
        }
        try {
            return objectMapper.readValue(value, EventLifecycleMessage.class);
        } catch (JsonProcessingException e) {
            throw new InvalidLifecycleMessageException("Lifecycle record is not valid JSON for schema v1", e);
        }
    }
}
