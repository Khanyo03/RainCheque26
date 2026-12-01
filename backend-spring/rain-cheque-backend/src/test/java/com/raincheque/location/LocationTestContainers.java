package com.raincheque.location;

import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Container definitions shared by the location container tests. Creating a container object does not
 * need Docker; it is only started by the Testcontainers extension, and the test classes are annotated
 * with {@code @Testcontainers(disabledWithoutDocker = true)} so they are skipped where Docker is missing.
 */
final class LocationTestContainers {

    /** Same major versions as the local install (PostgreSQL 17, PostGIS 3.5). */
    static final DockerImageName POSTGIS_IMAGE =
            DockerImageName.parse("postgis/postgis:17-3.5").asCompatibleSubstituteFor("postgres");

    /** Same image as docker/docker-compose.yml. */
    static final DockerImageName KAFKA_IMAGE = DockerImageName.parse("apache/kafka:3.9.0");

    private LocationTestContainers() {
    }

    static PostgreSQLContainer<?> postgis() {
        return new PostgreSQLContainer<>(POSTGIS_IMAGE)
                .withDatabaseName("raincheque")
                .withUsername("raincheque")
                .withPassword("raincheque-test");
    }

    static KafkaContainer kafka() {
        return new KafkaContainer(KAFKA_IMAGE);
    }
}
