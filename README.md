> **Real-data result:** RF R² 0.301 / NDVI-only R² 0.071; RF wins by ΔR² 0.229 on Landsat scene LC09_L2SP_144051_20240505_02_T1 (2024-05-05). See [docs/RF_VS_NDVI_BASELINE.md](docs/RF_VS_NDVI_BASELINE.md).

# Bengaluru Urban Heat Monitor

[![Java CI](https://github.com/sridharjrao07-bit/urbanheat_map/actions/workflows/ci.yml/badge.svg)](https://github.com/sridharjrao07-bit/urbanheat_map/actions/workflows/ci.yml)

Java 17 and Maven desktop application for discrete, monitored point readings across Bengaluru. Temperatures from seed.sql are illustrative examples, not measured field data. CSV and manually logged readings retain their source; Open-Meteo supplies modeled near-surface air temperature. The map displays individual points and never interpolates a continuous surface.

## Features

- Compare monitored sites against an equal-weight mean of available green reference sites.
- Explore per-site priority scores, day/night readings, what-if scenarios, site metadata, and report history.
- Import and export CSV readings, collect manual readings, fetch modeled Open-Meteo temperatures, and export a PDF snapshot.
- Provide admin write controls and read-only analyst screens. Database credentials remain workstation-side, so this is intended for a trusted desktop, not public deployment.
- Keep incomplete map-tile views usable through a monitored-point readings table.

## Architecture

JavaFX views call small analysis services and JDBC DAOs. DAOs borrow connections from a three-connection HikariCP pool to PostgreSQL/PostGIS; Flyway schema changes live in `src/main/resources/db/migration`, while `seed.sql` contains illustrative development data. Leaflet renders discrete points in a JavaFX WebView, and Open-Meteo supplies modeled air temperatures with returned grid-cell coordinates checked for shared cells. Google Java Format is enforced in Maven and CI.

## Screenshots

![Priorities dashboard](docs/screenshots/priorities.png)

![Observed day and night trends](docs/screenshots/trends.png)


## Build and launch

Install a Java 17 JDK and Maven 3.9 or later. From this directory run:

```powershell
mvn clean test
mvn javafx:run
```

The first authenticated user must already exist in Supabase. The JavaFX login is suitable only for a trusted workstation. Someone controlling that workstation can inspect the program and database credentials; it is not a security boundary.

## Local PostGIS development

Copy `.env.example` to `.env`, replace the local owner/app password placeholders with separate unique values, and make the app password match in `SUPABASE_DB_PASSWORD`:

```powershell
Copy-Item .env.example .env
docker compose up -d
docker compose ps
```

Compose starts PostGIS, applies Flyway migrations, then loads the explicitly illustrative `seed.sql`. For an empty local admin account, run the interactive command from a terminal; it prompts for a username and a 12+ character password twice, hashes it with BCrypt, and has no built-in password:

```powershell
mvn -B javafx:run "-Djavafx.args=--create-admin"
```

Then start the desktop app with `mvn javafx:run`. The `.env` database URL uses `sslmode=disable` for localhost only. Do not reuse local development credentials on Supabase or a public server.

## Supabase setup

Use the project's **Session Pooler** connection string on port **5432**, which is the IPv4-compatible endpoint. Do not use the Transaction Pooler. Keep credentials out of Git. Set `SUPABASE_DB_URL`, `SUPABASE_DB_USER`, and `SUPABASE_DB_PASSWORD` in the launch environment, use an ignored project-root `.env` file, or copy `config.properties.example` to an untracked `src/main/resources/config.properties` and fill it in. The URL must use `sslmode=require`. Configuration precedence is process environment, `.env`, then `config.properties`.

Create a trusted desktop database role before running Flyway. For example, execute this in Supabase's SQL Editor using a unique secret and keep the value private. Local Compose creates its own role automatically.

```sql
CREATE ROLE uhims_app LOGIN PASSWORD 'use-a-unique-secret-here';
```

Then apply the versioned migrations with Maven (or set Flyway's `desktopRole` placeholder to the role you created):

```powershell
mvn -B flyway:migrate `
  -Dflyway.url="jdbc:postgresql://<host>:5432/<database>?sslmode=require" `
  -Dflyway.user="<migration-owner>" `
  -Dflyway.password="<migration-password>" `
  -Dflyway.placeholders.desktopRole=uhims_app
```

Flyway runs versions `V1`–`V9` in order. `V1` installs PostGIS into the `extensions` schema and creates the baseline tables; later versions apply the data integrity, spatial index, archival, audit, row-level policies, and least-privilege grants. `seed.sql` is optional illustrative data; the ten sites and 30 example observations on 2025-08-15 are not field observations, and the script can be rerun without duplicating them.

For an existing database that was upgraded manually before Flyway was introduced, first inspect duplicate timestamps and confirm the schema matches versions `V1`–`V7`:

```sql
SELECT location_id, recorded_at, count(*)
FROM public.temperature_readings
GROUP BY location_id, recorded_at
HAVING count(*) > 1;
```

Resolve returned duplicate groups and review legacy out-of-range rows before adoption. Once the existing schema has been verified against versions `V1`–`V7`, run `mvn -B flyway:baseline -Dflyway.baselineVersion=7` with the same connection properties shown above, then run `mvn -B flyway:migrate` with `-Dflyway.placeholders.desktopRole=uhims_app`. Do not baseline an older or partially upgraded database at version 7; apply the required data migrations first. Back up the database before schema changes.

Create the first application admin from an interactive terminal with `mvn -B javafx:run "-Djavafx.args=--create-admin"`. The command requests a username and a 12+ character password twice, stores only its BCrypt hash, and does not ship or assume a default password. Keep migration-owner credentials separate from the application role. PostgreSQL RLS applies to direct JDBC roles; migration V8 grants policies only to Flyway's `desktopRole` placeholder and V9 grants that role its limited SQL rights. No Data API policies are created. Never expose the app role or its credentials to a public client.

For campus networks, test outbound TCP port 5432 to the Session Pooler host in PowerShell with `Test-NetConnection -ComputerName <session-pooler-host> -Port 5432`; `TcpTestSucceeded` should be `True`. If blocked, ask campus IT whether the pooler host and port may be allowed; VPN workarounds are network-policy dependent. Verify that the Supabase project is active before the demo. As of 2026-12-01, Supabase says Free projects with too little database activity over roughly a week may be paused; the activity threshold is not a guarantee. An authorized owner can restore a paused project from the dashboard, after which database connection availability can take time. Check the [current pausing guide](https://supabase.com/docs/guides/platform/free-project-pausing) and [pricing page](https://supabase.com/pricing) close to the demo; policy and limits can change and uptime is not guaranteed.

## Collect and analyze

The app uses Asia/Kolkata calendar dates. Morning is 06:00–11:59, Afternoon 12:00–17:59, Night 18:00–05:59. Post-midnight readings are grouped with the night that began on the previous evening. The query loads only the selected day/night window and the latest prior reading for each green reference site. An observed baseline averages readings within each reference site, then gives each reference site equal weight. A fallback may use one reference observation no older than 24 hours; older observations are flagged and the baseline, UHI, and priority remain unavailable. Analysis snapshots retain their date for matching dashboard values, PDF labels, and report metadata.

CSV import accepts `location_code,recorded_at,temperature_c`, an optional fourth `source` column, and the five-column export including `model_grid_cell`. Supported sources include `Manual`, `CSV`, `Open-Meteo API`, `Seed`, and `Synthetic`. Seed and synthetic readings remain visible as illustrative context but are excluded from measured baselines, UHI, and priority calculations. `src/main/resources/data/sample-readings.csv` labels all sample rows `Seed`. Timestamps must be ISO-8601 instants with an explicit UTC offset, for example `2025-08-15T08:00:00+05:30`. Excel UTF-8 BOMs and trailing blank rows are handled; temperatures must be between −10 and 60 °C and future timestamps are rejected. Duplicate location/timestamp pairs within an import file are skipped after the first occurrence. Inserts are batched and the database unique index safely skips duplicates already stored or inserted concurrently. Invalid rows are returned with their row number and reason. CSV is an alternative weather input, not an offline replacement for Supabase. Exported files keep original provenance, including Open-Meteo grid center, and can be imported again.

Open-Meteo requests current `temperature_2m` for the stored coordinates in one multi-location request without an API key. It is modeled near-surface air temperature, not a field sensor reading. These values are excluded from the reference baseline, site UHI, and priority score. When direct observations are absent, a separately labeled chart can show modeled temperatures as context. The returned grid-center coordinate is retained with each reading. The app checks all monitored sites for shared grid cells; it reports affected sites in the dashboard and PDF, and keeps grid provenance on CSV export. Older model readings without grid metadata are checked for repeated temperatures across three or more sites. A negative measured mean UHI also triggers a source and coverage warning. Open-Meteo availability and tile coverage vary. A point table remains available if map tiles are incomplete. Supabase remains required for application data.

Run all Flyway migrations on an empty database, or baseline an already-migrated database at the matching version after reviewing its schema. Migration V4 adds temperature and location consistency constraints, rejects future readings, and enables row-level security. Migration V8 grants policies to only the configured desktop role; V9 grants it the corresponding least-privilege SQL rights. These migrations do not add Data API policies. Migration V7 makes location archival permanent and enables the append-only audit log. Verify Supabase Data API access is restricted as intended in the project settings. The desktop app's direct database connection uses the configured database role; do not use the public anon key as that role.

For a rehearsal, run Flyway migrations and then `seed.sql`, sign in with your provisioned admin, open **Collect readings**, import `src/main/resources/data/sample-readings.csv`, and analyze 2025-08-15 Afternoon. Then try the map, trend, scenario, and PDF/history flows. The sample CSV supplies example readings; it does not make the application database offline-capable.

## Interpretation limits

UHI is the monitored-site temperature minus the selected reference baseline. The four zone thresholds (2, 4, and 6 °C boundaries) are illustrative project thresholds. The heuristic score weights are in `src/main/resources/priority.properties`; the PDF varies each weight independently by ±20%, renormalizes, and reports each site's resulting rank range. These weights are a screening choice, not empirically calibrated. Recommendations triggered by local factors identify potential contributors, not measured correlations or causal evidence. A scenario changes score factors while holding observed UHI fixed; it does not predict temperature changes and is never saved. Nearest monitored green reference distance is straight-line distance, not walking distance or measured cooling reach. Trend differences are descriptive and do not prove a mechanism.

No machine-learning result or satellite-derived land-use metric is presented. Ten monitored site records and illustrative sample readings do not support credible cross-validated model performance or feature importance. Landsat/Sentinel processing also needs a defined date range, cloud filtering, and a configured Google Earth Engine project. Those measurements should be added before model fitting so a future R² is based on independent, representative observations rather than repeated records from the same ten sites.

## City-scale satellite workflow

The optional research pipeline is documented in [docs/CITY_SCALE_METHODOLOGY.md](docs/CITY_SCALE_METHODOLOGY.md). It exports Landsat 8/9 Level-2 surface temperature and spectral predictors from Earth Engine, fits an exploratory RF on spatially blocked pixel samples (never the ten sensor sites), and compares the raster at held-out ground sites. The seeded locations and readings remain illustrative. The workflow needs a configured GEE project, authoritative city boundary, confirmed site coordinates, and real sensor CSV before producing maps or validation claims. See [docs/CITY_SCALE_INPUTS.md](docs/CITY_SCALE_INPUTS.md) for setup and [gee/bengaluru_lst_pipeline.js](gee/bengaluru_lst_pipeline.js) and [analysis/train_city_lst.py](analysis/train_city_lst.py) for code. The checked-in `outputs/offline_demo.html` is a synthetic smoke-test only; it explicitly says no real Landsat scene was downloaded. A real-data demo requires scene-derived inputs.

PDF export uses the same in-memory analysis snapshot shown by the dashboard and stores report metadata with a name snapshot. Site coverage, missing baselines, fallback method, model-grid warnings, and priority-rank sensitivity are shown explicitly. Locations are archived instead of deleted, preserving their readings and report history while excluding them from current analysis. Location creation, updates, and archival append immutable audit entries. Analyst screens disable write actions; this is application-level role enforcement only. The shared desktop database credential can still write directly, so the workstation remains trusted and this is not a public deployment security boundary. A thin authenticated API with server-side authorization and row-level policies is the longer-term way to remove database credentials from the desktop. The project supports discussion of SDG 11 (Sustainable Cities and Communities) and SDG 13 (Climate Action); it does not claim to measure progress against either goal.

## Automated checks

Run `mvn spotless:check test`. Apply Google Java Format with `mvn spotless:apply`. Unit tests cover auth throttling and analyst login, night grouping, threshold boundaries, weights and rank sensitivity, equal-weight reference aggregation, missing and fallback baselines, invalid land-use budgets, CSV duplicate handling, shared model-grid warnings, partial weather outcomes, PDF snapshot values, and non-persistent scenario calculations. With migrations applied and a configured local `.env`, run the read-only Supabase/PostGIS smoke test using `mvn -Duhims.supabase.integration=true -Dtest=SupabaseIntegrationTest test`; it checks the seed, admin presence, date-filtered reads, and nearest-reference distance. Open-Meteo availability, OSM tiles, and JavaFX rendering still require their respective network services or graphical environment.


## Synthetic smoke-test appendix

The separate research pipeline has a reproducible synthetic smoke test: spatial-block RF R² 0.861 / RMSE 0.774 °C; NDVI-only baseline R² 0.877 / RMSE 0.728 °C; city-mean baseline R² -0.107 / RMSE 2.185 °C. NDVI-only wins because the synthetic target is approximately linear in NDVI. These are not Bengaluru observations. See [docs/RF_VS_NDVI_BASELINE.md](docs/RF_VS_NDVI_BASELINE.md) and [data/synthetic/DATASET_NOTICE.txt](data/synthetic/DATASET_NOTICE.txt).
