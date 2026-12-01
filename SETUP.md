# Bengaluru Urban Heat Monitor

Java 17 and Maven desktop application for discrete, monitored point readings across Bengaluru. Temperatures from seed.sql are illustrative examples, not measured field data. CSV and manually logged readings retain their source; Open-Meteo supplies modeled near-surface air temperature. The map displays individual points and never interpolates a continuous surface.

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

Provision a first admin from a trusted local Java environment that has the jBCrypt dependency. Generate a BCrypt hash (never use a shipped default password) with `BCrypt.hashpw(password, BCrypt.gensalt(12))`, then insert it in the SQL Editor:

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
GRANT SELECT, INSERT, UPDATE, DELETE ON public.locations TO uhims_app;
GRANT SELECT, INSERT ON public.temperature_readings, public.analysis_reports TO uhims_app;
GRANT USAGE, SELECT ON SEQUENCE public.locations_location_id_seq,
  public.temperature_readings_reading_id_seq, public.analysis_reports_report_id_seq TO uhims_app;
```

Keep SQL Editor/admin credentials separate from the application role.

For campus networks, test outbound TCP port 5432 to the Session Pooler host in PowerShell with `Test-NetConnection -ComputerName <session-pooler-host> -Port 5432`; `TcpTestSucceeded` should be `True`. If blocked, ask campus IT whether the pooler host and port may be allowed; VPN workarounds are network-policy dependent. Verify that the Supabase project is active before the demo. As of 2026-12-01, Supabase says Free projects with too little database activity over roughly a week may be paused; the activity threshold is not a guarantee. An authorized owner can restore a paused project from the dashboard, after which database connection availability can take time. Check the [current pausing guide](https://supabase.com/docs/guides/platform/free-project-pausing) and [pricing page](https://supabase.com/pricing) close to the demo; policy and limits can change and uptime is not guaranteed.

## Collect and analyze

The app uses Asia/Kolkata calendar dates. Morning is 06:00–11:59, Afternoon 12:00–17:59, Night 18:00–05:59. Night readings before dawn and after dusk are grouped by the local date on which they occurred. An observed baseline gives each reference site equal weight. The fallback never uses a future reading; when no eligible baseline exists, UHI and priority are unavailable.

The built-in sample CSV uses `location_code,recorded_at,temperature_c`; timestamps must be ISO-8601 instants with an explicit UTC offset, for example `2025-08-15T08:00:00+05:30`. A fourth `source` column is optional for exports; without it, rows are labeled `CSV`. Duplicate location/timestamp pairs within an import file are skipped after the first occurrence. Invalid rows are returned with their row number and reason. CSV is an alternative weather input, not an offline replacement for Supabase. Exported files keep original provenance and can be imported again.

Open-Meteo requests current `temperature_2m` for each stored coordinate without an API key. It is a modeled near-surface air temperature, not a field sensor reading. Per-site failures should be reported alongside successes. OSM tiles may be unavailable even when application data are available; a point table provides a fallback. Supabase remains required for application data.

For a rehearsal, run the schema and seed scripts, sign in with your provisioned admin, open **Collect readings**, import `src/main/resources/data/sample-readings.csv`, and analyze 2025-08-15 Afternoon. Then try the map, trend, scenario, and PDF/history flows. The sample CSV supplies example readings; it does not make the application database offline-capable.

## Interpretation limits

UHI is the monitored-site temperature minus the selected reference baseline. The four zone thresholds (2, 4, and 6 °C boundaries) are illustrative project thresholds. The priority score is a transparent screening rule combining UHI and local land-use/traffic inputs. Recommendations triggered by those inputs identify potential contributors, not measured correlations or causal evidence. A scenario changes score factors while holding observed UHI fixed; it does not predict temperature changes and is never saved. Nearest monitored green reference distance is straight-line distance, not walking distance or measured cooling reach. Trend differences are descriptive and do not prove a mechanism.

PDF export uses the same in-memory analysis snapshot shown by the dashboard and stores report metadata with a name snapshot so report history survives location deletion. Site coverage and missing baselines are shown explicitly. The project supports discussion of SDG 11 (Sustainable Cities and Communities) and SDG 13 (Climate Action); it does not claim to measure progress against either goal.

## Automated checks

Run `mvn test`. Unit tests cover threshold boundaries, score tiers and rounding, equal-weight reference aggregation, missing and fallback baselines, invalid land-use budgets, CSV duplicate handling, partial weather outcomes, PDF snapshot values, and non-persistent scenario calculations. With a configured local `.env`, run the read-only Supabase/PostGIS smoke test using `mvn -Duhims.supabase.integration=true -Dtest=SupabaseIntegrationTest test`; it checks the seed, admin presence, DAOs, and nearest-reference distance. Open-Meteo availability, OSM tiles, and JavaFX rendering still require their respective network services or graphical environment.
