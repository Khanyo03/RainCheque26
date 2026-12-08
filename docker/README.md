# Docker Compose stack

Requires Docker Engine with Compose v2 (`docker compose`). On machines that cannot run Docker
(for example Windows 10 1909), use the native setup in [docs/discovery/local-setup.md](../docs/discovery/local-setup.md).

## Start

```sh
cd docker
cp .env.example .env      # fill in the required secrets
docker compose --env-file .env up --build
```

Compose stops with an error naming the variable if a required secret is missing. Required and
optional variables are listed in [docs/discovery/environment-variables.md](../docs/discovery/environment-variables.md#docker-compose).

The backend runs with the `local` profile. Flyway (`db/migration/postgresql` plus the local seed in
`db/seed/postgresql`, V1-V5) creates the schema, the PostGIS extension and the seed data. No `database/init` scripts are mounted.

## URLs

| Service | URL |
|---|---|
| Frontend | http://localhost:3000 |
| Backend API | http://localhost:8081/api/v1 |
| Swagger UI | http://localhost:8081/swagger-ui.html |
| Health (readiness) | http://localhost:8081/actuator/health/readiness |
| WebSocket | ws://localhost:8081/ws |
| Kafka (from host) | localhost:9092 (containers use `kafka:19092`) |
| PostgreSQL | localhost:5432, database `raincheque`, user `POSTGRES_USER` |
| pgAdmin | http://localhost:5050 |

If you change the frontend port, update `APP_CORS_ALLOWED_ORIGINS` to the exact origin.
`VITE_*` values are baked in at build time, so rebuild the frontend after changing them.

## Reset

```sh
docker compose down -v    # removes postgres_data and kafka_data
```

The Postgres image moved from PostGIS 15 to 17. A volume created by 15 will not start under 17;
run `docker compose down -v` once.
