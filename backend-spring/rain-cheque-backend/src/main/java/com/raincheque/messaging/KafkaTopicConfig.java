package com.raincheque.messaging;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.config.TopicConfig;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

import java.util.concurrent.TimeUnit;

@Configuration
@ConditionalOnProperty(name = "raincheque.kafka.enabled", havingValue = "true")
public class KafkaTopicConfig {

    @Bean
    public NewTopic lifecycleTopic(
            @Value("${raincheque.kafka.topic.lifecycle:raincheque.events.lifecycle.v1}") String name) {
        return TopicBuilder.name(name)
                .partitions(3)
                .replicas(1)
                .config(TopicConfig.RETENTION_MS_CONFIG, String.valueOf(TimeUnit.DAYS.toMillis(7)))
                .build();
    }

    @Bean
    public NewTopic lifecycleDltTopic(
            @Value("${raincheque.kafka.topic.lifecycle-dlt:raincheque.events.lifecycle.v1.DLT}") String name) {
        return TopicBuilder.name(name)
                .partitions(1)
                .replicas(1)
                .build();
    }
}
