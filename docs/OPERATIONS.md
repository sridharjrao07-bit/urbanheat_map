# Operations Guide

Procedures for running, configuring, and checking Bengaluru Urban Heat Monitor. The desktop database connection is intended for a trusted workstation; do not expose its credentials to a browser or public client.

## Local PostGIS

Install Docker Desktop with its Linux container engine enabled. Copy `.env.example` to `.env`, replace the owner and app password placeholders, and keep `UHIMS_DB_PASSWORD` equal to `UHIMS_APP_DB_PASSWORD`. Keep the owner credentials separate:

```powershell
Copy-Item .env.example .env
docker compose up -d
docker compose ps
```

Compose starts PostGIS, creates the `uhims_app` database role, applies Flyway versions V1–V10, then loads `seed.sql`. Those ten sites and example readings are illustrative, not measured field observations. Confirm `database`, `migrate`, and `seed` completed successfully with `docker compose ps` and `docker compose logs migrate seed`.

Create the initial application admin from an interactive terminal. This command uses owner-only `UHIMS_DB_OWNER_URL`, `UHIMS_DB_OWNER_USER`, and `UHIMS_DB_OWNER_PASSWORD`; do not run it with the restricted app role:

```powershell
mvn -B javafx:run "-Djavafx.args=--create-admin"
```

The CLI requests a username and a password of at least 12 characters twice, stores a BCrypt hash, and supplies no preset password. Start the normal app with `mvn javafx:run`. Local Compose uses `sslmode=disable`; use that only for localhost.

To stop containers without removing the local database volume, run `docker compose down`. Preserve the volume when keeping local data.

## Supabase PostgreSQL

Use the Supabase Session Pooler connection string on port 5432. Do not use the transaction pooler. Keep credentials out of Git. Configure `UHIMS_DB_URL`, `UHIMS_DB_USER`, and `UHIMS_DB_PASSWORD` through the process environment, the ignored project-root `.env`, or an external `config.properties` selected with `UHIMS_CONFIG_FILE`. Legacy `SUPABASE_DB_URL`, `SUPABASE_DB_USER`, and `SUPABASE_DB_PASSWORD` names remain supported as fallbacks. Configuration is read from the process environment, `.env`, then the external properties file; it is never loaded from the application classpath or packaged JAR. Remote URLs must use `sslmode=require`.

Create a dedicated desktop role in the SQL Editor using a unique password. Run migrations with a separate owner/migration role:

```sql
CREATE ROLE uhims_app LOGIN PASSWORD 'use-a-unique-secret-here';
```

```powershell
mvn -B flyway:migrate `
  -Dflyway.url="jdbc:postgresql://<host>:5432/<database>?sslmode=require" `
  -Dflyway.user="<migration-owner>" `
  -Dflyway.password="<migration-password>" `
  -Dflyway.placeholders.desktopRole=uhims_app
```

Flyway applies versions in `src/main/resources/db/migration`. V1 installs PostGIS and creates the baseline schema. V4 adds integrity checks and enables row-level security. V7 adds permanent location archival and immutable audit records. V8 creates role-specific row-level policies, V9 grants limited SQL privileges, and V10 validates existing integrity constraints and removes app-role permission to create users. Admin creation therefore requires owner credentials. These migrations do not create Data API policies. Never use the public anon key as the JDBC database role.

### Adopting a database migrated manually

Back up the database first. Review duplicate reading timestamps and legacy out-of-range values:

```sql
SELECT location_id, recorded_at, count(*)
FROM public.temperature_readings
GROUP BY location_id, recorded_at
HAVING count(*) > 1;
```

Resolve duplicates and confirm the existing schema matches Flyway versions V1–V7 before baselining:

```powershell
mvn -B flyway:baseline `
  -Dflyway.url="jdbc:postgresql://<host>:5432/<database>?sslmode=require" `
  -Dflyway.user="<migration-owner>" `
  -Dflyway.password="<migration-password>" `
  -Dflyway.baselineVersion=7
mvn -B flyway:migrate -Dflyway.placeholders.desktopRole=uhims_app
```

Do not baseline an older or partially upgraded schema at version 7. Confirm the Flyway schema history before starting the app.

## Collecting and analyzing readings

The app uses Asia/Kolkata calendar dates. Morning is 06:00–11:59, Afternoon 12:00–17:59, and Night 18:00–05:59; after-midnight readings belong to the night that began the prior evening. Site UHI is available only when a non-reference reading has an eligible, time-matched manual reference reading. Reference sites form the baseline and are not scored against themselves.

CSV import accepts `location_code,recorded_at,temperature_c`, an optional `source`, and exported rows that also include `model_grid_cell`. Timestamps must be ISO-8601 with an explicit UTC offset. Temperatures must be between −10 °C and 60 °C, future readings are rejected, and duplicate site/timestamp rows are skipped. CSV, Seed, Synthetic, Manual, and Open-Meteo provenance is retained; Seed and Synthetic data are excluded from measured UHI and priority calculations.

Open-Meteo provides modeled near-surface air temperature, not a field sensor reading. The app retains returned grid-cell coordinates, flags shared cells, and excludes these values from measured reference baselines and UHI. Archived locations and their readings remain in the database but are excluded from current analysis. Location creation, updates, and archiving append audit-log entries.

## City-scale research workflow

See [the research analysis guide](../analysis/README.md), [the methodology](CITY_SCALE_METHODOLOGY.md), and [the methodology status](CITY_SCALE_METHODOLOGY_STATUS.md). Real Landsat scene results are pixel-level same-scene holdout metrics. No field sensor CSV was available for pilot validation in this build. Keep the supplied synthetic smoke-test outputs labeled synthetic.

## Verification and troubleshooting

Run formatting, Checkstyle, the unit suite, and create the JaCoCo report at `target/site/jacoco/`:

```powershell
mvn -B spotless:check verify
```

The GitHub Actions workflow creates an empty PostGIS database, migrates it through V1–V10, and separately migrates an upgrade database through V6 before applying the remaining versions. It also exercises table-scoped RLS and DAO integration checks.

For a local read-only database smoke test after migrations and seed data are loaded:

```powershell
mvn -Duhims.database.integration=true -Dtest=DatabaseIntegrationTest test
```

To include the test that writes and then cleans up temporary data, also pass `-Duhims.integration.write=true`. The database integration checks require a configured PostgreSQL database with the expected schema, seed locations, readings, and admin user. Never set those flags against an unapproved or production database. Unit tests do not need database credentials.

If a remote connection fails, verify the project is active and test TCP port 5432 to the Session Pooler host with `Test-NetConnection`. A campus firewall may block this port; ask the network administrator about approved access. Check Supabase's current [pausing guide](https://supabase.com/docs/guides/platform/free-project-pausing) and [pricing](https://supabase.com/pricing) before a demo, because service policies can change.
