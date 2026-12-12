**Real Landsat result:** At approximately 100 m training support, 5 km spatial holdout RF R² 0.375 / RMSE 2.421 °C; NDVI-only R² 0.109 / RMSE 2.891 °C; city-mean R² −0.029. Gradient boosting scored 0.386 / 2.400 °C and was the best tested model; RF exceeds NDVI-only by 0.266 R². Scene: `LC09_L2SP_144051_20240505_02_T1`. These same-scene LST reconstruction metrics are not field validation. Full comparisons and provenance are in [the baseline report](docs/RF_VS_NDVI_BASELINE.md) and [real metrics](outputs/real/metrics.json).

# Bengaluru Urban Heat Monitor

[![Java CI](https://github.com/sridharjrao07-bit/urbanheat_map/actions/workflows/ci.yml/badge.svg)](https://github.com/sridharjrao07-bit/urbanheat_map/actions/workflows/ci.yml)
[![CodeQL](https://github.com/sridharjrao07-bit/urbanheat_map/actions/workflows/codeql.yml/badge.svg)](https://github.com/sridharjrao07-bit/urbanheat_map/actions/workflows/codeql.yml)
[![Dependabot](https://img.shields.io/badge/Dependabot-enabled-025E8C?logo=dependabot)](.github/dependabot.yml)
[![JaCoCo report](https://img.shields.io/badge/coverage-JaCoCo%20artifact-25A162?logo=jacoco)](https://github.com/sridharjrao07-bit/urbanheat_map/actions/workflows/ci.yml)

Bengaluru Urban Heat Monitor is a JavaFX desktop application for comparing temperatures at monitored sites against a time-matched green reference baseline. A separate Python pipeline explores Landsat surface temperature at city scale. The desktop app maps measured or modeled points; it does not interpolate a continuous temperature surface.

## Quick start

Requirements: Java 17+, Maven 3.9+, and Docker Compose.

1. Copy `.env.example` to `.env` and set unique local passwords. Keep
   `UHIMS_DB_OWNER_*` strictly for Flyway migrations and the provisioning CLI.
   The runtime app uses `UHIMS_DB_URL`/`UHIMS_DB_USER`/`UHIMS_DB_PASSWORD`
   (synced with `UHIMS_APP_DB_PASSWORD`) on the `uhims_app` LOGIN role; no
   default or hardcoded admin password exists.

   ```powershell
   Copy-Item .env.example .env
   # Edit .env and set unique owner and runtime-app passwords.
   ```

2. Start PostGIS and apply Flyway migrations (V1–V15) plus illustrative seed
   rows:

   ```powershell
   docker compose up -d
   docker compose ps
   ```

3. Optionally provision a per-user PostgreSQL login (owner credentials required;
   no default or hardcoded admin password exists):

   ```powershell
   mvn javafx:run "-Djavafx.args=--create-user demo_admin --role admin --generate-password"
   ```

   Or create a per-user analyst/admin login:

   ```powershell
   mvn javafx:run "-Djavafx.args=--create-user field_analyst --role analyst"
   ```

4. Launch the desktop app. The embedded localhost API starts on 127.0.0.1 and
   the dark-glass frontend loads in a JavaFX WebView:

   ```powershell
   mvn javafx:run
   ```

   Sign in with a provisioned `admin` or `analyst` account. Admin-only actions
   (save reading, import CSV, archive site, export PDF) are guarded by
   `AuthService.requireAdmin`; analyst sessions remain read-only.

Compose applies Flyway migrations and loads illustrative seed rows. See
[docs/OPERATIONS.md](docs/OPERATIONS.md) for migration, provisioning, and
verification details.

> The ten seeded sites and readings are illustrative examples, not measured
> field observations. Site UHI is computed only from eligible measured readings
> paired with a time-matched green reference baseline.

## What makes the monitor different

- **Evidence-first heat screening:** site UHI is calculated only from eligible measured readings paired with a time-matched green reference. Modeled Open-Meteo values and illustrative seed/synthetic rows remain visible as context, but are not silently treated as field evidence.
- **Spatial independence warnings:** shared weather-model grid cells are surfaced so multiple coordinates are not mistaken for independent observations.
- **Decision support, not a black box:** priority scores expose configurable weights, contribution columns, recommendation triggers, and a what-if simulator. Scenario scores are screening aids—not promised cooling forecasts.
- **Dark-glass observatory UI:** a bundled glassmorphism frontend runs in a JavaFX WebView against the embedded localhost API, with 3D tilt cards, scroll-triggered reveals, animated KPI monoliths, a holographic hotspot workbench, and a slide-over What-If lab. Theme presets are Quartz (default), Alpine, and Canopy.
- **Traceable outputs:** PDF snapshots are written to disk with SHA-256 digests; report history retains the PDF path, digest, active weights, and provenance so past snapshots can be opened and re-exported.

## Architecture

```mermaid
flowchart LR
  Operator --> JavaFX[JavaFX desktop / WebView]
  JavaFX --> API[Embedded localhost API (127.0.0.1)]
  API --> Services[Analysis and reporting services]
  API --> Auth[Session auth + requireAdmin guard]
  Services --> DAO[JDBC data access]
  DAO --> PostGIS[(PostgreSQL and PostGIS)]
  Services --> Weather[Open-Meteo air-temperature API]
  Research[Python Landsat pipeline] --> Raster[GeoTIFFs, metrics, and demo]
  Raster --> ResearchDocs[City-scale research outputs]
```

The database schema is versioned in [Flyway migrations](src/main/resources/db/migration). The city-scale research pipeline is maintained separately from the discrete-site desktop analysis.

### Local API

`mvn javafx:run` starts an embedded JSON server bound to `127.0.0.1` on an ephemeral port. The JavaFX WebView loads the bundled frontend from that URL. Endpoints cover sessions (`/api/auth/login`, `/api/auth/logout`, `/api/session`, `/api/auth/me`), analysis (`/api/bootstrap`, `/api/sites/{id}/trend`), city-scale context (`/api/city/summary`), admin-gated mutations (`/api/readings`, `/api/import-csv`, `/api/sites/{id}/archive`), and traceable PDF snapshots (`/api/reports`, `/api/reports/{id}/pdf`). All database writes are gated by `AuthService.requireAdmin` at the service layer and by `uhims.api_role` row-level policy at the database level. Request-scoped roles are reset before each connection returns to HikariCP. Mutating requests require the `X-UHIMS-Request: 1` header and the exact loopback `Host`; cookies use `HttpOnly` and `SameSite=Strict`.

## Results and interpretation

The real-data result above comes from one Landsat 9 Level-2 scene acquired 2024-05-05 (reported cloud cover 0.02%; details transcribed from the user-supplied acquisition log). The 30 m export grid was aggregated to approximately 100 m for training to reflect coarser thermal support. Its spatial holdout tests same-scene LST reconstruction; it does not measure independent air-temperature accuracy. No real field sensor data was supplied, so pilot validation was skipped. Feature importance is model attribution, not causal evidence. The NDVI perturbation is model sensitivity, not a cooling forecast.

The JavaFX Leaflet view includes optional satellite/model raster layers and 243 single-scene ward summaries. Ten bundled map coordinates are illustrative examples, not measured sites. Regenerate those app assets after updating the real run with `python analysis/ward_zonal_stats.py` and `python analysis/build_city_scale_app_assets.py`.

The reproducible synthetic smoke test is documented separately: spatial-block RF R² 0.861 / RMSE 0.774 °C; NDVI-only R² 0.877 / RMSE 0.728 °C; city-mean R² −0.107 / RMSE 2.185 °C. The generator includes multiple predictor terms, a spatial term, and noise; NDVI has the largest explicit coefficient and correlated predictors let the one-feature baseline score well on this small fixture. These are synthetic values, not Bengaluru results. See [the comparison report](docs/RF_VS_NDVI_BASELINE.md).

## Limitations

- Desktop UHI is based on monitored near-surface temperatures and a time-matched reference baseline. Open-Meteo temperatures are modeled air temperatures, not field readings.
- Seed rows are illustrative. They must not be reported as observations.
- Site scores and thresholds are screening aids, not empirically calibrated predictions or causal estimates.
- Satellite LST is a surface measurement and differs from air temperature. RMSE between those quantities is withheld unless commensurate measured LST exists.
- The scene-level RF score describes pixel holdout reproduction within one scene; it is not independent field validation or proof of transfer to another date.
- Analyst/read-only behavior and database credentials are intended for a trusted workstation, not a public deployment.

The city-scale assets and offline demo live under `data/real/` and `outputs/`; their provenance and status are described in [the methodology status report](docs/CITY_SCALE_METHODOLOGY_STATUS.md). The ten ground-site comparison uses no real sensors in this build cycle.
