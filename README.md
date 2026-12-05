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

JavaFX views call small analysis services and JDBC DAOs. DAOs borrow connections from a three-connection HikariCP pool to Supabase PostgreSQL/PostGIS; schema and seed scripts are kept at the repository root. Leaflet renders discrete points in a JavaFX WebView, and Open-Meteo supplies modeled air temperatures with returned grid-cell coordinates checked for shared cells. Google Java Format is enforced in Maven and CI.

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

## Supabase setup

Use the project's **Session Pooler** connection string on port **5432**, which is the IPv4-compatible endpoint. Do not use the Transaction Pooler. Keep credentials out of Git. Set `SUPABASE_DB_URL`, `SUPABASE_DB_USER`, and `SUPABASE_DB_PASSWORD` in the launch environment, use an ignored project-root `.env` file, or copy `config.properties.example` to an untracked `src/main/resources/config.properties` and fill it in. The URL must use `sslmode=require`. Configuration precedence is process environment, `.env`, then `config.properties`.

Run `schema.sql`, then `seed.sql`, in the Supabase SQL Editor. PostGIS is installed in the `extensions` schema when available; the schema script adds that schema to its search path so an existing PostGIS installation in `public` also works. The ten sites and 30 example observations on 2025-08-15 are illustrative, not field observations. Re-running seed.sql does not duplicate locations or sample readings.

Existing Supabase projects need migrations 001–004 before running the updated app. First inspect duplicate timestamps:

```sql
SELECT location_id, recorded_at, count(*)
FROM public.temperature_readings
GROUP BY location_id, recorded_at
HAVING count(*) > 1;
```

Resolve returned duplicate groups from their source records, then run `migration_001_reading_dedup.sql`, `migration_002_model_grid_cell.sql`, `migration_003_integrity_and_rls.sql`, `migration_005_seed_synthetic_sources.sql`, `migration_006_nearest_reference_gist.sql`, and `migration_007_location_archive_audit.sql` in the SQL Editor. Migration 001 refuses to discard observations and creates the uniqueness guarantee used by inserts. Migration 003 rejects new invalid readings and enables RLS. Migration 005 adds the `Seed` and `Synthetic` source labels. Migration 006 adds the spatial index used by single-site nearest-reference lookups. Migration 007 archives locations and records immutable location-change audit entries. Review and correct legacy out-of-range rows separately.

Provision a first admin from a trusted local Java environment that has the jBCrypt dependency. Generate a BCrypt hash (never use a shipped default password) with `BCrypt.hashpw(password, BCrypt.gensalt(12))`, then insert it in the SQL Editor:

The login accepts standard `$2a$`, `$2b$`, and `$2y$` BCrypt prefixes.

```sql
INSERT INTO public.users(username,password_hash,role)
VALUES ('your-admin-name','PASTE_A_FRESH_BCRYPT_HASH_HERE','admin');
```

Use a dedicated database role for the workstation, grant only the required rights, and avoid using the Supabase owner role for daily access. For example, run a variant of this in the SQL Editor, replacing the password before use and keeping it private:

```sql
CREATE ROLE uhims_app LOGIN PASSWORD 'use-a-unique-secret-here';
GRANT CONNECT ON DATABASE postgres TO uhims_app;
GRANT USAGE ON SCHEMA public, extensions TO uhims_app;
GRANT SELECT ON public.users TO uhims_app;
GRANT SELECT, INSERT, UPDATE ON public.locations TO uhims_app;
GRANT SELECT, INSERT ON public.temperature_readings, public.analysis_reports TO uhims_app;
GRANT USAGE, SELECT ON SEQUENCE public.locations_location_id_seq,
  public.temperature_readings_reading_id_seq, public.analysis_reports_report_id_seq TO uhims_app;
```

Keep SQL Editor/admin credentials separate from the application role. Because PostgreSQL RLS also applies to direct JDBC roles, run `migration_004_desktop_role_policies.sql` after replacing its placeholder with the exact `SUPABASE_DB_USER` role. It grants that trusted role policies only on the tables and operations the app uses; the SQL grants above remain the upper bound. No Data API policies are created. Never expose this role or its credentials to a public client. A fresh installation can run `schema.sql` and `seed.sql`, create the role and grants above, then run migration 004.

For campus networks, test outbound TCP port 5432 to the Session Pooler host in PowerShell with `Test-NetConnection -ComputerName <session-pooler-host> -Port 5432`; `TcpTestSucceeded` should be `True`. If blocked, ask campus IT whether the pooler host and port may be allowed; VPN workarounds are network-policy dependent. Verify that the Supabase project is active before the demo. As of 2026-12-01, Supabase says Free projects with too little database activity over roughly a week may be paused; the activity threshold is not a guarantee. An authorized owner can restore a paused project from the dashboard, after which database connection availability can take time. Check the [current pausing guide](https://supabase.com/docs/guides/platform/free-project-pausing) and [pricing page](https://supabase.com/pricing) close to the demo; policy and limits can change and uptime is not guaranteed.

## Collect and analyze

The app uses Asia/Kolkata calendar dates. Morning is 06:00–11:59, Afternoon 12:00–17:59, Night 18:00–05:59. Post-midnight readings are grouped with the night that began on the previous evening. The query loads only the selected day/night window and the latest prior reading for each green reference site. An observed baseline averages readings within each reference site, then gives each reference site equal weight. A fallback may use one reference observation no older than 24 hours; older observations are flagged and the baseline, UHI, and priority remain unavailable. Analysis snapshots retain their date for matching dashboard values, PDF labels, and report metadata.

CSV import accepts `location_code,recorded_at,temperature_c`, an optional fourth `source` column, and the five-column export including `model_grid_cell`. Supported sources include `Manual`, `CSV`, `Open-Meteo API`, `Seed`, and `Synthetic`. Seed and synthetic readings remain visible as illustrative context but are excluded from measured baselines, UHI, and priority calculations. `src/main/resources/data/sample-readings.csv` labels all sample rows `Seed`. Timestamps must be ISO-8601 instants with an explicit UTC offset, for example `2025-08-15T08:00:00+05:30`. Excel UTF-8 BOMs and trailing blank rows are handled; temperatures must be between −10 and 60 °C and future timestamps are rejected. Duplicate location/timestamp pairs within an import file are skipped after the first occurrence. Inserts are batched and the database unique index safely skips duplicates already stored or inserted concurrently. Invalid rows are returned with their row number and reason. CSV is an alternative weather input, not an offline replacement for Supabase. Exported files keep original provenance, including Open-Meteo grid center, and can be imported again.

Open-Meteo requests current `temperature_2m` for the stored coordinates in one multi-location request without an API key. It is modeled near-surface air temperature, not a field sensor reading. These values are excluded from the reference baseline, site UHI, and priority score. When direct observations are absent, a separately labeled chart can show modeled temperatures as context. The returned grid-center coordinate is retained with each reading. The app checks all monitored sites for shared grid cells; it reports affected sites in the dashboard and PDF, and keeps grid provenance on CSV export. Older model readings without grid metadata are checked for repeated temperatures across three or more sites. A negative measured mean UHI also triggers a source and coverage warning. Open-Meteo availability and tile coverage vary. A point table remains available if map tiles are incomplete. Supabase remains required for application data.

Run migrations 003, 004, and 007 on an existing project after reviewing legacy rows. Migration 003 adds temperature and location consistency constraints for new or changed rows, rejects future readings, and enables row-level security on all application tables. Migration 004 grants policies to only the configured desktop database role; it does not add Data API policies. Migration 007 makes location archival permanent and enables the append-only audit log. Verify Supabase Data API access is restricted as intended in the project settings. The desktop app's direct database connection uses the configured database role; do not use the public anon key as that role.

For a rehearsal, run the schema and seed scripts, sign in with your provisioned admin, open **Collect readings**, import `src/main/resources/data/sample-readings.csv`, and analyze 2025-08-15 Afternoon. Then try the map, trend, scenario, and PDF/history flows. The sample CSV supplies example readings; it does not make the application database offline-capable.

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
