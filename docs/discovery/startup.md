# Starting RainCheque (event discovery)

Pick one route:

| Route | Needs | Use when |
|---|---|---|
| A. Native Windows | PostgreSQL 17 + PostGIS 3.5, Kafka 3.9.1, JDK 17, Maven, Node | Full stack on a machine without Docker (this Windows 10 1909 machine) |
| B. Docker Compose | Docker Engine + Compose v2 | Full stack in containers |
| C. Dev H2 quick start | JDK 17, Maven, Node | UI and API work without Postgres/Kafka; no map projection or live updates |

## Prerequisites

### A. Native Windows
Install steps are in [local-setup.md](local-setup.md). In short:
- PostgreSQL 17 (EDB installer) with the PostGIS 3.5 bundle. Database `raincheque`, owner `raincheque`. Run `CREATE EXTENSION postgis;` in that database as `postgres` (Flyway's V3 also runs `CREATE EXTENSION IF NOT EXISTS`, which needs that privilege if you skip this).
- Kafka 3.9.1 in KRaft mode at `C:\kafka`, `log.dirs=C:/kafka/data`, storage formatted once.
- JDK 17 at `C:\Users\Admin\jdk-17.0.12_windows-x64_bin\jdk-17.0.12`. Kafka and Maven both need it; newer JDKs break the build (see Troubleshooting).
- Maven and Node/npm on `PATH`.

### B. Docker Compose
Follow [docker/README.md](../../docker/README.md): copy `docker/.env.example` to `docker/.env`, fill the secrets, `docker compose --env-file .env up --build`. Frontend on http://localhost:3000, backend on http://localhost:8081. The checks below apply, using `docker compose exec` for `psql` and the Kafka CLI.

### C. Dev H2 quick start
No Postgres or Kafka. The `dev` profile uses in-memory H2 and `data.sql`; Flyway is off and the location projection, Kafka and WebSocket are disabled, so `/discover` has no map data.

```
cd backend-spring\rain-cheque-backend
set SPRING_PROFILES_ACTIVE=dev
set SPRING_SECURITY_JWT_SECRET=<at least 32 characters>
set APP_QR_SECRET=<secret>
set PAYSTACK_API_KEY=<sk_test_...>
mvn spring-boot:run
```

Then start the frontend as in step 4 below.

## Route A: start order

Open a separate `cmd` window for each step.

### 1. PostgreSQL
The EDB installer registers a Windows service (named like `postgresql-x64-17`). Start it from `services.msc`, or as administrator:

```
net start postgresql-x64-17
```

### 2. Kafka

```
set JAVA_HOME=C:\Users\Admin\jdk-17.0.12_windows-x64_bin\jdk-17.0.12
set PATH=%JAVA_HOME%\bin;%PATH%
cd C:\kafka
bin\windows\kafka-server-start.bat config\kraft\server.properties
```

Wait for `Kafka Server started`. Leave the window open.

### 3. Backend

```
set JAVA_HOME=C:\Users\Admin\jdk-17.0.12_windows-x64_bin\jdk-17.0.12
set PATH=%JAVA_HOME%\bin;%PATH%
set MAVEN_OPTS=-Djavax.net.ssl.trustStoreType=Windows-ROOT
set SPRING_PROFILES_ACTIVE=local
set DB_URL=jdbc:postgresql://localhost:5432/raincheque
set DB_USERNAME=raincheque
set DB_PASSWORD=<db password>
set KAFKA_BOOTSTRAP_SERVERS=localhost:9092
set SPRING_SECURITY_JWT_SECRET=<at least 32 characters>
set APP_QR_SECRET=<secret>
set PAYSTACK_API_KEY=<sk_test_...>
set PAYSTACK_WEBHOOK_SECRET=<webhook secret>
set APP_CORS_ALLOWED_ORIGINS=http://localhost:5173
cd C:\RainCheque\RainCheque26\backend-spring\rain-cheque-backend
mvn spring-boot:run
```

Do not quote values in `set` and do not leave trailing spaces. The backend listens on http://localhost:8081. All variables: [environment-variables.md](environment-variables.md).

### 4. Frontend
`frontend\RAIN-CHEQUE\.env` (git-ignored):

```
VITE_API_BASE_URL=http://localhost:8081/api/v1
VITE_GOOGLE_MAPS_API_KEY=<browser key>
VITE_GOOGLE_MAPS_MAP_ID=<map id, or leave unset for DEMO_MAP_ID>
VITE_REALTIME_ENABLED=true
VITE_PLACES_ENABLED=false
```

```
cd C:\RainCheque\RainCheque26\frontend\RAIN-CHEQUE
npm install
npm run dev
```

Vite serves on http://localhost:5173. `VITE_*` values are read at startup; restart `npm run dev` after changing `.env`.

## What happens on the first start

1. **Flyway** applies V1 (schema), V2 (local seed from `db/seed/postgresql`), V3 (PostGIS + `event_location`), V4 (geometry index) and V5 (outbox `correlation_id`). Hibernate then validates the schema (`ddl-auto: validate`). Later starts apply only new migrations.
2. **Backfill**: the location module publishes a lifecycle message for each existing event through the outbox to Kafka (topic `raincheque.events.lifecycle.v1`, created on demand).
3. **Projection**: the consumer reads those messages and upserts `event_location`. Within a few seconds the seeded events with venue coordinates appear on the map.

In `prod`, Flyway applies V1, V3, V4, V5 only; seed data is never applied (see [DEPLOYMENT.md](../../DEPLOYMENT.md) section 5).

## Checking each part

| Part | Check | Expected |
|---|---|---|
| Backend ready | `curl http://localhost:8081/actuator/health/readiness` | `"status":"UP"` (includes `db` and `kafka`) |
| Migrations | `psql -U raincheque -d raincheque -c "SELECT version, description, success FROM flyway_schema_history ORDER BY installed_rank;"` | Versions 1-5, all `t` |
| Projection | `psql -U raincheque -d raincheque -c "SELECT count(*) FROM event_location;"` | Greater than 0 after the backfill |
| Kafka | `C:\kafka\bin\windows\kafka-topics.bat --bootstrap-server localhost:9092 --list` (JDK 17 `set` lines first) | Includes `raincheque.events.lifecycle.v1` |
| Map | Open http://localhost:5173/discover | Markers around the seeded venues |
| WebSocket | Sidebar of `/discover` | Green "Live" badge. "Live updates paused" means the socket is down; the map still works over HTTP. |

## Troubleshooting

| Symptom | Cause | Fix |
|---|---|---|
| Compile fails in Lombok with `EndPosTable` / `NoSuchFieldError` | Built with JDK 27 | Use JDK 17: set `JAVA_HOME` and `PATH` as in step 3; check `java -version` and `mvn -v`. |
| `PKIX path building failed` while Maven downloads | JVM truststore does not trust the corporate/Windows root CA | `set MAVEN_OPTS=-Djavax.net.ssl.trustStoreType=Windows-ROOT` |
| `target` cannot be deleted, or `NoClassDefFoundError` mid-build | Another java.exe or VS Code's Java server holds files in `target` | `taskkill /f /im java.exe`, close VS Code, `rmdir /s /q target`, rebuild. |
| `CREATE EXTENSION postgis` fails: `libwinpthread-1.dll` missing | PostGIS bundle did not install the DLL | Copy `libwinpthread-1.dll` from the bundle zip's `bin` into PostgreSQL's `bin`, restart the service. |
| Kafka fails to start with log-dir / file locking errors | Windows file locking in the KRaft log dir after an unclean stop | Stop Kafka, delete `C:\kafka\data`, re-run `kafka-storage.bat random-uuid` and `kafka-storage.bat format -t <uuid> -c config\kraft\server.properties`, start again. Topics are recreated; the backfill repopulates the projection. |
| Backend fails on startup naming `app.cors.allowed-origins` | An origin with a trailing slash (`http://localhost:5173/`) or `*` | Use exact origins, no trailing slash, comma-separated. |
| Backend fails on startup about the Paystack provider | `PAYSTACK_API_KEY` not set (Paystack is enabled in every profile) | Set `PAYSTACK_API_KEY` (a test key is fine locally). |
| Compile error `illegal character: '\ufeff'` | File written by PowerShell with a UTF-8 BOM | Re-save the file as UTF-8 without BOM. |
| Vitest: worker timeouts / `Timeout starting forks runner` | Too many workers on this machine | `npx vitest run --maxWorkers=2` |

## Shutdown and reset

Shutdown: `Ctrl+C` in the frontend, backend and Kafka windows (in that order), then `net stop postgresql-x64-17` if you want the service stopped.

Reset the database (all data is lost). `flyway clean` is disabled, so do it by hand as the superuser:

```
psql -U postgres -d raincheque
DROP SCHEMA public CASCADE;
CREATE SCHEMA public AUTHORIZATION raincheque;
CREATE EXTENSION postgis;
```

The next backend start re-applies V1-V5 and backfills the projection. To clear Kafka too, stop it and follow the log-dir row in Troubleshooting. Do not use `database/reset-db.sql` or `database/init/*.sql`; they are legacy H2-era files.
