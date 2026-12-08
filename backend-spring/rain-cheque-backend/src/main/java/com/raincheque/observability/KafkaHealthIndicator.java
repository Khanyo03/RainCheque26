package com.raincheque.observability;

import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.DescribeClusterOptions;
import org.apache.kafka.clients.admin.DescribeClusterResult;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.health.AbstractHealthIndicator;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Health contributor {@code kafka}, part of the readiness group. Checks the broker with
 * {@code describeCluster} and a short timeout. Only registered when {@code raincheque.kafka.enabled=true}.
 */
@Component("kafkaHealthIndicator")
@ConditionalOnProperty(name = "raincheque.kafka.enabled", havingValue = "true")
public class KafkaHealthIndicator extends AbstractHealthIndicator {

    private final Supplier<Admin> adminFactory;
    private final Duration timeout;

    // Two constructors: without @Autowired Spring looks for a no-arg constructor and fails at startup.
    @Autowired
    public KafkaHealthIndicator(KafkaAdmin kafkaAdmin,
                                @Value("${raincheque.kafka.health.timeout-ms:3000}") long timeoutMs) {
        this(() -> AdminClient.create(kafkaAdmin.getConfigurationProperties()), Duration.ofMillis(timeoutMs));
    }

    KafkaHealthIndicator(Supplier<Admin> adminFactory, Duration timeout) {
        super("Kafka health check failed");
        this.adminFactory = adminFactory;
        this.timeout = timeout;
    }

    @Override
    protected void doHealthCheck(Health.Builder builder) throws Exception {
        Admin admin = adminFactory.get();
        try {
            int timeoutMs = (int) timeout.toMillis();
            DescribeClusterResult result = admin.describeCluster(new DescribeClusterOptions().timeoutMs(timeoutMs));
            String clusterId = result.clusterId().get(timeoutMs, TimeUnit.MILLISECONDS);
            int nodes = result.nodes().get(timeoutMs, TimeUnit.MILLISECONDS).size();
            builder.up().withDetail("clusterId", clusterId).withDetail("nodes", nodes);
        } finally {
            admin.close(timeout);
        }
    }
}
