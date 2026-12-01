package com.raincheque.location;

import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;

/**
 * Container definitions shared by the location container tests. Creating a container object does not
 * need Docker; it is only started by the Testcontainers extension, and the test classes are annotated
 * with {@code @Testcontainers(disabledWithoutDocker = true)} so they are skipped where Docker is missing.
 */
final class LocationTestContainers {

    /** Same major versions as the local install (PostgreSQL 17, PostGIS 3.5). */
    static final DockerImageName POSTGIS_IMAGE =
            DockerImageName.parse("postgis/postgis:17-3.5").asCompatibleSubstituteFor("postgres");

    /**
     * apache/kafka 3.9.0 does not start under Testcontainers (testcontainers-java#9506: container exits with
     * code 1, wait for "Transitioning from RECOVERY to RUNNING" times out), so the tests pin 3.8.1. This is
     * intentionally different from docker/docker-compose.yml; the 3.9.x clients work against a 3.8 broker.
     */
    static final DockerImageName KAFKA_IMAGE = DockerImageName.parse("apache/kafka:3.8.1");

    private LocationTestContainers() {
    }

    static PostgreSQLContainer<?> postgis() {
        return new PostgreSQLContainer<>(POSTGIS_IMAGE)
                .withDatabaseName("raincheque")
                .withUsername("raincheque")
                .withPassword("raincheque-test");
    }

    static KafkaContainer kafka() {
        return new KafkaContainer(KAFKA_IMAGE).withStartupTimeout(Duration.ofMinutes(2));
    }
}
