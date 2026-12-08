# Running with the local profile

The `local` profile (`application-local.yml`) runs the backend against native PostgreSQL + PostGIS and Kafka. The `dev` profile (H2) is unchanged and remains the default.

## Environment variables

| Variable | Default | Purpose |
|---|---|---|
| `DB_URL` | `jdbc:postgresql://localhost:5432/raincheque` | JDBC URL |
| `DB_USERNAME` | `raincheque` | DB user |
| `DB_PASSWORD` | none (required) | DB password |
| `RAINCHEQUE_KAFKA_ENABLED` | `true` in `local` | Enables outbox relay / Kafka |
| `KAFKA_BOOTSTRAP_SERVERS` | `localhost:9092` | Kafka brokers |
| `RAINCHEQUE_LOCATION_ENABLED` | `true` in `local` | Enables location projection |

The app also needs the variables the other profiles need (`SPRING_SECURITY_JWT_SECRET`, `APP_QR_SECRET`). Set them in your shell or `.env`; never commit values. Every variable, with defaults and the secrets policy: [environment-variables.md](environment-variables.md).

## Start

```
set SPRING_PROFILES_ACTIVE=local
set DB_PASSWORD=<your password>
mvn spring-boot:run
```

Flyway runs on startup using `classpath:db/migration/postgresql` (schema) and `classpath:db/seed/postgresql` (local seed, V2) with `baseline-on-migrate=false`. Hibernate runs with `ddl-auto: validate`, so the schema comes from the migrations. H2 `data.sql` is not executed (`spring.sql.init.mode: never`). Full start order and checks: [startup.md](startup.md).

## Windows native install notes

- PostgreSQL 17 (EDB installer) plus the PostGIS 3.5 bundle (Stack Builder or zip). Database `raincheque`, user `raincheque`, then run `CREATE EXTENSION postgis;` in that database.
- The PostGIS bundle can miss `libwinpthread-1.dll`. If `CREATE EXTENSION postgis` fails with a missing DLL, copy `libwinpthread-1.dll` from the `bin` folder of the PostGIS bundle zip into PostgreSQL's `bin` folder, then restart the service.
- Kafka 3.9.1 in KRaft mode at `C:\kafka`, with `log.dirs=C:/kafka/data` in `config\kraft\server.properties`. Format the storage once, then start the broker on `localhost:9092`.

## Docker alternative

`docker/docker-compose.yml` now uses `postgis/postgis:15-3.5-alpine` so PostGIS is available there too.

## Container tests (PostGIS + Kafka)

Two test classes run the location module against real infrastructure using Testcontainers:

| Class | Containers | What it checks |
|---|---|---|
| `JdbcEventLocationRepositoryContainerTest` | `postgis/postgis:17-3.5` | Flyway V1-V5 (schema + seed folders) on a fresh database, the versioned upsert guard, `findNearby` (metres, ordering, null and non-null date/category filters, limit), `findInBounds` (inclusive edges, antimeridian split, filters). |
| `LocationKafkaProjectionContainerTest` | `postgis/postgis:17-3.5`, `apache/kafka:3.9.0` | Full application context with `raincheque.location.enabled=true`, `raincheque.kafka.enabled=true`, Flyway and `ddl-auto: validate`: lifecycle JSON on `raincheque.events.lifecycle.v1` is projected, older versions are ignored, invalid JSON goes to `raincheque.events.lifecycle.v1.DLT` without blocking later records, and the `raincheque.location.projection` counters are in the application `MeterRegistry`. |

Both classes use `@Testcontainers(disabledWithoutDocker = true)`. Without a reachable Docker daemon they are reported as skipped and `mvn test` stays green. Testcontainers logs an error such as "Could not find a valid Docker environment" during the Docker check; that message is expected and does not fail the build.

- **This Windows 10 1909 machine:** Docker cannot run, so the container tests are always skipped here. They run in CI.
- **CI:** `.github/workflows/backend-ci.yml` runs `./mvnw verify` on `ubuntu-latest`, which has Docker, so both classes run there. Surefire's default includes (`*Test`) pick them up; no failsafe or exclude configuration is involved. The first run pulls the two images (about 1 minute).
- **Another machine with Docker** (Docker Desktop, or any daemon Testcontainers can find via `DOCKER_HOST`):

```
mvn test -Dtest="*ContainerTest"
```

No local PostgreSQL or Kafka is needed; the tests start and stop their own containers on random ports, and each test class uses throwaway credentials.
