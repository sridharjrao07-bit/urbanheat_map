**Real Landsat result:** RF spatial-holdout R² 0.301 / RMSE 2.562 °C; NDVI-only R² 0.071 / RMSE 2.952 °C; city-mean R² −0.033. The RF wins by ΔR² 0.229 on scene `LC09_L2SP_144051_20240505_02_T1`. These are same-scene pixel metrics, not field validation. See [the full comparison](docs/RF_VS_NDVI_BASELINE.md).

# Bengaluru Urban Heat Monitor

[![Java CI](https://github.com/sridharjrao07-bit/urbanheat_map/actions/workflows/ci.yml/badge.svg)](https://github.com/sridharjrao07-bit/urbanheat_map/actions/workflows/ci.yml)
[![CodeQL](https://github.com/sridharjrao07-bit/urbanheat_map/actions/workflows/codeql.yml/badge.svg)](https://github.com/sridharjrao07-bit/urbanheat_map/actions/workflows/codeql.yml)
[![Dependabot](https://img.shields.io/badge/Dependabot-enabled-025E8C?logo=dependabot)](.github/dependabot.yml)
[![JaCoCo report](https://img.shields.io/badge/coverage-JaCoCo%20artifact-25A162?logo=jacoco)](https://github.com/sridharjrao07-bit/urbanheat_map/actions/workflows/ci.yml)

Bengaluru Urban Heat Monitor is a JavaFX desktop application for comparing temperatures at monitored sites against a time-matched green reference baseline. A separate Python pipeline explores Landsat surface temperature at city scale. The desktop app maps measured or modeled points; it does not interpolate a continuous temperature surface.

## Quick start

Requirements: Java 17+, Maven 3.9+, and Docker Compose.

1. Copy `.env.example` to `.env` and replace the owner/app password placeholders. Set `SUPABASE_DB_PASSWORD` to the same value as `UHIMS_APP_DB_PASSWORD`.
2. Start local PostGIS. Compose applies Flyway migrations and loads illustrative seed rows.

   ```powershell
   Copy-Item .env.example .env
   docker compose up -d
   ```

3. Create the first local administrator interactively. There is no default admin password.

   ```powershell
   mvn -B javafx:run "-Djavafx.args=--create-admin"
   ```

4. Launch the app.

   ```powershell
   mvn javafx:run
   ```

See [docs/OPERATIONS.md](docs/OPERATIONS.md) for remote database setup, migration adoption, data collection, and verification commands.

## Architecture

```mermaid
flowchart LR
  Operator --> JavaFX[JavaFX desktop]
  JavaFX --> Services[Analysis and reporting services]
  JavaFX --> WebView[Leaflet map in JavaFX WebView]
  Services --> DAO[JDBC data access]
  DAO --> PostGIS[(PostgreSQL and PostGIS)]
  Services --> Weather[Open-Meteo air-temperature API]
  Research[Python Landsat pipeline] --> Raster[GeoTIFFs, metrics, and demo]
  Raster --> ResearchDocs[City-scale research outputs]
```

The database schema is versioned in [Flyway migrations](src/main/resources/db/migration). The city-scale research pipeline is maintained separately from the discrete-site desktop analysis.

## Results and interpretation

The real-data result above comes from a single Landsat 9 Level-2 scene. Its spatial holdout tests how well the model reproduces that scene's LST pixels; it does not measure independent air-temperature accuracy. No real field sensor data was supplied, so pilot field validation was skipped. Feature importance is model attribution, not causal evidence. The NDVI perturbation is model sensitivity, not a cooling forecast.

The reproducible synthetic smoke test is documented separately: spatial-block RF R² 0.861 / RMSE 0.774 °C; NDVI-only R² 0.877 / RMSE 0.728 °C; city-mean R² −0.107 / RMSE 2.185 °C. NDVI-only wins because the synthetic target is approximately linear in NDVI. These are synthetic values, not Bengaluru results. See [the comparison report](docs/RF_VS_NDVI_BASELINE.md).

## Limitations

- Desktop UHI is based on monitored near-surface temperatures and a time-matched reference baseline. Open-Meteo temperatures are modeled air temperatures, not field readings.
- Seed rows are illustrative. They must not be reported as observations.
- Site scores and thresholds are screening aids, not empirically calibrated predictions or causal estimates.
- Satellite LST is a surface measurement and differs from air temperature. RMSE between those quantities is withheld unless commensurate measured LST exists.
- The scene-level RF score describes pixel holdout reproduction within one scene; it is not independent field validation or proof of transfer to another date.
- Analyst/read-only behavior and database credentials are intended for a trusted workstation, not a public deployment.

The city-scale assets and offline demo live under `data/real/` and `outputs/`; their provenance and status are described in [the methodology status report](docs/CITY_SCALE_METHODOLOGY_STATUS.md). The ten ground-site comparison uses no real sensors in this build cycle.
