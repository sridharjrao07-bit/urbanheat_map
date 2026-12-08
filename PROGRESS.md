# Engineering Backlog Progress

Iteration: 18
Current task: T18 — JaCoCo, Dependabot, CodeQL, and badges (DONE)

| ID | Status | Summary |
|---|---|---|
| T1 | DONE | Non-reference readings use nearest manual reference readings within the configurable 30-minute tolerance. |
| T2 | DONE | Removed the cross-period latest-reference fallback; baseline is unavailable when no selected-period reference matches within 30 minutes. |
| T3 | DONE | Reference results now have unavailable UHI/priority and the explicit “Reference (baseline)” zone label. |
| T4 | DONE | Added Seed/Synthetic sources; example readings are labeled and excluded from measured UHI analysis. |
| T5 | DONE | Corrected the PDF title to “Urban Heat Island Screening — Bengaluru” and added an exact text assertion. |
| T6 | DONE | Replaced analysis provenance strings with sealed Observed/Unavailable baseline results and retained rendered wording. |
| T7 | DONE | Split selection, baseline calculation, scoring, and warning logic into helpers; site metadata warnings use a single ID map. |
| T8 | DONE | Invalid, missing, or unreadable priority weights now log a WARNING with the fallback reason. |
| T9 | DONE | Added typed ReadingSource and AreaType enums with database labels; updated models, persistence, CSV, UI, and analysis. |
| T10 | DONE | Removed wildcard imports and one-letter locals, narrowed broad catches, formatted pom.xml, and enforced Checkstyle rules. |
| T11 | DONE | Single-site nearest-reference lookup uses a GIST-indexed spatial query; local PostGIS test is opt-in. |
| T12 | DONE | DAO constructors accept an injectable connection provider and retain application-default constructors. |
| T13 | DONE | Unknown usernames receive a dummy BCrypt check; per-account synchronization serializes lookup, password verification, and lockout accounting; stale and excess attempt entries are evicted. |
| T14 | DONE | Locations are archived without cascading history deletion; active queries exclude them and DB triggers write append-only audit entries. |
| T15 | DONE | Nine Flyway migrations passed against local PostGIS on a clean database and on an upgrade path from V6 through V9. |
| T16 | DONE | Local Compose PostGIS, migrations, and seed completed; integration tests passed with an isolated test role and no skipped tests. |
| T17 | DONE | Replaced the long README with overview/quickstart/architecture/limitations; moved procedures to OPERATIONS.md and unified the display name. |
| T18 | DONE | JaCoCo generates an artifact, Dependabot checks Maven/actions weekly, CodeQL scans Java, and README badges link to these checks. |

## Iteration 1 details

- Status: DONE.
- Files changed for T1: `src/main/java/com/uhims/service/HeatCalculatorService.java`, `src/main/resources/priority.properties`, `src/test/java/com/uhims/service/HeatCalculatorServiceTest.java`, `src/test/java/com/uhims/service/PdfReportServiceTest.java`, `PROGRESS.md`.
- Added regression coverage for out-of-window references, a matched reference, and nearest-timestamp selection. Updated the PDF provenance assertion for the new matching method.
- Verification: `mvn -B spotless:apply spotless:check test` completed successfully with 36 tests, 0 failures, 0 errors, and 3 skipped database integration tests. Build used Maven 3.9.9 and JDK 25.0.1, compiling with Java release 17.
- Maven was obtained from the Apache archive after the package-manager attempt did not find a Maven package.
- Next task: T2 — remove time-of-day-mixing fallback.

## Iteration 3 details

- Status: DONE.
- Files changed for T3: `src/main/java/com/uhims/service/HeatCalculatorService.java`, `src/main/java/com/uhims/service/PdfReportService.java`, `src/test/java/com/uhims/service/HeatCalculatorServiceTest.java`, `src/test/java/com/uhims/service/PdfReportServiceTest.java`, `PROGRESS.md`.
- Added coverage for one, two, and three reference sites. Reference sites now have no UHI or priority and carry the explicit `Reference (baseline)` zone label; the map receives this value from the result and the dashboard already labels it. PDF output now states that reference sites are not scored against their own baseline.
- Removed obsolete PDF copy for the deleted cross-period fallback as part of the PDF correction.
- Verification: `mvn -B spotless:apply spotless:check test` passed with 37 tests, 0 failures, 0 errors, and 3 skipped database integration tests.
- Next task: T4 — add Seed/Synthetic reading-source labels.

## Iteration 5 details

- Status: DONE.
- Files changed for T5: `src/main/java/com/uhims/service/PdfReportService.java`, `src/test/java/com/uhims/service/PdfReportServiceTest.java`, `PROGRESS.md`.
- The new exact-title assertion failed against the old “Association” title and passed after correction.
- Verification: `mvn -B spotless:apply spotless:check test` passed with 40 tests, 0 failures, 0 errors, and 3 skipped database integration tests.
- Next task: T6 — replace string baseline provenance with a sealed interface.

## Iteration 7 details

- Status: DONE.
- Files changed for T7: `src/main/java/com/uhims/service/HeatCalculatorService.java`, `PROGRESS.md`.
- Extracted reading selection, baseline calculation, site scoring, and metric-related warnings into focused helpers. Replaced repeated site-ID stream searches in model-grid warning construction with a single lookup map. Test sources were not changed for this behavior-preserving refactor.
- Verification: `mvn -B spotless:apply spotless:check test` passed with 40 tests, 0 failures, 0 errors, and 3 skipped database integration tests.
- Next task: T8 — warn when priority weights fall back to defaults.

## Iteration 9 details

- Status: DONE.
- Files changed for T9: new `ReadingSource.java` and `AreaType.java`; typed `TemperatureReading` and `Location`; updated reading/location DAOs, CSV import, weather service, heat/trend analysis, location editor, collection pane, dashboard, PDF, enum tests; `PROGRESS.md`.
- Enum labels exactly match the PostgreSQL values, including `Open-Meteo API`, `IT Corridor`, and `Green/Reference`. Compatibility constructors map existing string inputs into validated enums; persistence writes enum labels.
- Verification: `mvn -B spotless:apply spotless:check test` passed with 44 tests, 0 failures, 0 errors, and 3 skipped database integration tests.
- Next task: T10 — tighten Java style rules and naming/catch usage.

## Iteration 4 details

- Status: DONE.
- Files changed for T4: `schema.sql`, `migration_005_seed_synthetic_sources.sql`, `seed.sql`, `src/main/resources/data/sample-readings.csv`, `src/main/java/com/uhims/service/HeatCalculatorService.java`, `src/main/java/com/uhims/service/CsvImportService.java`, `src/main/java/com/uhims/ui/DashboardView.java`, `src/main/java/com/uhims/service/PdfReportService.java`, related tests, `README.md`, `PROGRESS.md`.
- Added Seed and Synthetic database source values and tagged seed/sample rows as Seed. CSV import accepts these labels. Such rows remain visible in temperature context and source lists, but are excluded from measured baselines, UHI, and priority; dashboard/PDF text marks them illustrative.
- Regression checks proved Seed CSV rows were rejected and Seed temperature incorrectly entered the baseline before the implementation.
- Verification: `mvn -B spotless:apply spotless:check test` passed with 40 tests, 0 failures, 0 errors, and 3 skipped database integration tests.
- Next task: T5 — correct PDF title wording.

## Iteration 6 details

- Status: DONE.
- Files changed for T6: `src/main/java/com/uhims/service/BaselineResult.java`, `src/main/java/com/uhims/service/HeatCalculatorService.java`, `src/main/java/com/uhims/ui/DashboardView.java`, `src/main/java/com/uhims/dao/ReportDAO.java`, `src/main/java/com/uhims/service/PdfReportService.java`, `src/test/java/com/uhims/service/HeatCalculatorServiceTest.java`, `PROGRESS.md`.
- `Analysis` now carries the sealed `BaselineResult` type (`Observed` or `Unavailable(reason)`). UI/PDF rendering and report persistence use `displayText()`. No `provenance.startsWith(...)` checks remain.
- Tests verify both result variants and the final suite preserves rendered baseline text.
- Verification: `mvn -B spotless:apply spotless:check test` passed with 40 tests, 0 failures, 0 errors, and 3 skipped database integration tests.
- Next task: T7 — split analysis into pure helpers and optimize site lookup.

## Iteration 8 details

- Status: DONE.
- Files changed for T8: `src/main/java/com/uhims/service/HeatCalculatorService.java`, `src/test/java/com/uhims/service/HeatCalculatorServiceTest.java`, `PROGRESS.md`.
- Priority-weight parsing is testable with supplied properties and logs a WARNING with a reason before using defaults. Added coverage for malformed, negative, and missing values; each case verifies the fallback and warning.
- Verification: `mvn -B spotless:apply spotless:check test` passed with 43 tests, 0 failures, 0 errors, and 3 skipped database integration tests. Test output includes WARNING entries for all three fallback reasons.
- Next task: T9 — introduce reading-source and area-type enums.

## Iteration 10 details

- Status: DONE.
- Files changed for T10: `pom.xml`, new `checkstyle.xml`, production Java sources with former wildcard imports, one-letter locals, and broad catches, and tests with wildcard imports removed; `PROGRESS.md`.
- Maven Checkstyle 3.6.0 / Checkstyle 10.21.1 is bound to `validate`. Rules reject wildcard imports and single-character local, method, and lambda parameter names. `pom.xml` is formatted for review.
- `mvn -B checkstyle:check` passed with 0 violations. `mvn -B spotless:apply spotless:check test` passed with 44 tests, 0 failures, 0 errors, and 3 skipped database integration tests.
- Next task: T11 — single-site nearest-reference query and spatial index.

## Iteration 11 details

- Status: DONE.
- Files changed for T11: `src/main/java/com/uhims/dao/LocationDAO.java`, `schema.sql`, new `migration_006_nearest_reference_gist.sql`, `README.md`, new `src/test/java/com/uhims/dao/LocationDAOLocalPostgisIntegrationTest.java`, `PROGRESS.md`.
- `LocationDAO.nearestReference(id)` now issues one parameterized query restricted to the requested site and chooses its nearest reference with PostGIS KNN ordering. Added a GIST index on `locations.geom` to the fresh schema and migration. The integration test only permits an explicitly enabled localhost database.
- Verification: `.tools/apache-maven-3.9.9/bin/mvn.cmd -B spotless:apply spotless:check test` passed with 45 tests, 0 failures, 0 errors, and 4 skipped database integration tests. The new local PostGIS integration test was skipped because no local database was configured; no remote database was used.
- Next task: T12 — inject database connections into DAOs.

## Iteration 12 details

- Status: DONE.
- Files changed for T12: new `src/main/java/com/uhims/dao/ConnectionProvider.java`, `LocationDAO.java`, `ReadingDAO.java`, `ReportDAO.java`, `UserDAO.java`, new `src/test/java/com/uhims/dao/DaoConnectionProviderTest.java`, `PROGRESS.md`.
- All JDBC DAOs now accept a connection provider while no-argument constructors keep the existing pooled `DatabaseConnection` behavior. Tests inject a provider that fails predictably and verify each DAO uses it without loading credentials or contacting a database.
- Verification: `.tools/apache-maven-3.9.9/bin/mvn.cmd -B spotless:apply spotless:check test` passed with 49 tests, 0 failures, 0 errors, and 4 skipped database integration tests.
- Next task: T13 — harden authentication timing and lockout handling.

## Iteration 13 details

- Status: DONE.
- Files changed for T13: `src/main/java/com/uhims/service/AuthService.java`, `src/test/java/com/uhims/service/AuthServiceTest.java`, `PROGRESS.md`.
- Unknown users now execute a dummy BCrypt verification. Per-account synchronization covers the lockout check, DAO lookup, password verification, and failure accounting so concurrent attempts cannot pass the threshold. Stale entries expire after 15 minutes, the map is capped at 10,000 accounts, and the oldest entry is evicted at capacity.
- Tests cover successful authentication/lockout, unknown-user password checks, stale-entry cleanup, capacity eviction, and BCrypt prefix compatibility.
- Verification: `.tools/apache-maven-3.9.9/bin/mvn.cmd -B spotless:apply spotless:check test` passed with 51 tests, 0 failures, 0 errors, and 4 skipped database integration tests.
- Next task: T14 — soft-delete locations and add audit logging.

## Iteration 14 details

- Status: DONE.
- Files changed for T14: `schema.sql`, new `migration_007_location_archive_audit.sql`, `migration_004_desktop_role_policies.sql`, `src/main/java/com/uhims/dao/LocationDAO.java`, `ReadingDAO.java`, `src/main/java/com/uhims/ui/LocationManagerPane.java`, `src/test/java/com/uhims/dao/LocationArchiveDaoTest.java`, `README.md`, `PROGRESS.md`.
- Locations now have `archived_at`; the UI and DAO archive instead of deleting, physical deletion and unarchiving are rejected, and the reading FK restricts deletes. Location creation/update/archive events create append-only audit records. Location lists, analysis, exports, and nearest-reference lookup ignore archived locations.
- Verification: `.tools/apache-maven-3.9.9/bin/mvn.cmd -B spotless:apply spotless:check test` passed with 52 tests, 0 failures, 0 errors, and 4 skipped database integration tests. The archive DAO test verified the parameterized UPDATE path. SQL trigger behavior still requires running migration 007 against PostGIS.
- Next task: T15 — adopt Flyway migrations.

## Iteration 15 details

- Status: PARTIAL.
- Files changed for T15: `pom.xml`, new `src/main/resources/db/migration/V1__baseline_schema.sql` through `V8__desktop_role_policies.sql`, `.github/workflows/ci.yml`, `README.md`; removed root `schema.sql` and the unversioned `migration_00x.sql` files; `PROGRESS.md`.
- Added Flyway Maven support and a versioned migration chain. CI creates a clean PostGIS database and a second database migrated first through version 6 and then upgraded to the latest version; it asserts V8 is recorded in both.
- Verification: `.tools/apache-maven-3.9.9/bin/mvn.cmd -B spotless:apply spotless:check test` passed with 52 tests, 0 failures, 0 errors, and 4 skipped database integration tests. Maven resolved the Flyway plugin. SQL migrations were not executed locally because Docker Desktop's PostGIS daemon was unavailable; CI will execute them after push.
- Next task: T16 — add local PostGIS compose and explicit admin creation.

## Iteration 16 details

- Status: PARTIAL.
- Files changed for T16: `docker-compose.yml`, `.env.example`, `docker/postgres/init/00-create-app-role.sh`, Flyway `V8__desktop_role_policies.sql` and new `V9__desktop_role_grants.sql`, `src/main/java/com/uhims/dao/UserDAO.java`, new `AdminProvisioner.java` and `AdminCreationCli.java`, `MainApp.java`, new `AdminProvisionerTest.java`, `.github/workflows/ci.yml`, `README.md`, `PROGRESS.md`.
- Compose provisions PostGIS, waits for it, applies Flyway V1–V9, then loads illustrative seed data. The `--create-admin` CLI prompt requires a 12+ character password and confirmation, stores BCrypt only, and has no default admin password. The app role has explicit insert privileges for this command.
- Verification: `docker compose --env-file .env.example config` passed. `.tools/apache-maven-3.9.9/bin/mvn.cmd -B spotless:apply spotless:check test` passed with 54 tests, 0 failures, 0 errors, and 4 skipped database integration tests. Docker commands could not start containers because Docker Desktop's Linux engine pipe is missing; bash syntax validation also could not run because bash/WSL is unavailable.
- Next task: T17 — restructure README, architecture, operations, and naming.

## Iteration 17 details

- Status: DONE.
- Files changed for T17: `README.md`, new `docs/OPERATIONS.md`, `pom.xml`, `src/main/java/com/uhims/service/PdfReportService.java`, `src/test/java/com/uhims/service/PdfReportServiceTest.java`, `PROGRESS.md`.
- The README now contains a short overview, Docker quick start, Mermaid architecture, current real and synthetic result summaries, and explicit limitations. Remote database setup, Flyway adoption, collection, and verification procedures moved to `docs/OPERATIONS.md`. Maven metadata and PDF title now use the same product name as both JavaFX windows: “Bengaluru Urban Heat Monitor.”
- Verification: `git diff --check` passed. `.tools/apache-maven-3.9.9/bin/mvn.cmd -B spotless:apply spotless:check test` passed with 54 tests, 0 failures, 0 errors, and 4 skipped database integration tests.
- Next task: T18 — add JaCoCo, Dependabot, and CodeQL to CI.

## Iteration 18 details

- Status: DONE.
- Files changed for T18: `pom.xml`, `.github/workflows/ci.yml`, new `.github/workflows/codeql.yml`, new `.github/dependabot.yml`, `README.md`, `docs/OPERATIONS.md`, `PROGRESS.md`.
- JaCoCo 0.8.16 instruments tests and writes HTML/XML reports; CI publishes the report artifact. Dependabot checks Maven and GitHub Actions weekly. CodeQL Action v4 builds and scans Java on pushes, pull requests, and a weekly schedule. README badges link to CI, CodeQL, Dependabot configuration, and the JaCoCo artifact workflow.
- Verification: `.tools/apache-maven-3.9.9/bin/mvn.cmd -B spotless:check verify` passed with 54 tests, 0 failures, 0 errors, and 4 skipped database integration tests. JaCoCo generated `target/site/jacoco/index.html` and `jacoco.xml`; line coverage was 35.0% (no minimum threshold is configured). `git diff --check` passed. Cloud CodeQL/Dependabot runs await the next GitHub Actions event.
- Backlog implementation finished. At this point T15 and T16 still required execution against a running PostGIS/Docker engine; Iteration 19 records that verification.

## Iteration 19 — Local PostGIS verification

- Status: DONE.
- Started the Compose PostGIS service using `.env.example`; the database became healthy, Flyway applied V1–V9, and the seed service inserted 10 illustrative locations and 30 illustrative readings.
- Created isolated `uhims_verify_fresh` and `uhims_verify_upgrade` databases. The clean database migrated through V9. The upgrade database migrated through V6, accepted seed data, and then applied V7–V9. The Flyway history confirms versions 6, 7, 8, and 9 succeeded.
- Verified table-scoped access: `uhims_app_test` sees the ten seeded locations and the untrusted role sees zero. The disposable integration-test role received DELETE only for test-row cleanup; the production `uhims_app` role grants in V9 were not changed.
- Verification: `.tools/apache-maven-3.9.9/bin/mvn.cmd -B spotless:check verify -Duhims.supabase.integration=true -Duhims.integration.write=true -Duhims.local.postgis.integration=true` passed: 54 tests, 0 failures, 0 errors, 0 skipped; Checkstyle reported 0 violations; JaCoCo report generated.
- Fixed the CI fixture grant to let the disposable integration role delete the row created by its cleanup test. This was discovered by running the integration tests locally.
- Docker Compose services remain available locally; use `docker compose --env-file .env.example ps` to inspect them. Verification databases and test roles are isolated and can be removed manually when no longer needed.

## Iteration 20 — Dashboard refresh, auth lockout, and heat signal dial verification

- Status: DONE.
- Fixed `src/main/java/com/uhims/ui/HeatSignalDial.java` to use `AccessibleRole.IMAGE_VIEW` instead of `AccessibleRole.CANVAS` (which is unavailable in JavaFX 21.0.5 and failed compilation on `27fad1f`), and applied `spotless:apply` formatting to `DashboardView.java` and `HeatSignalDial.java`.
- Python analysis tests (`python -m unittest discover -s analysis/tests -t . -v`): 3 tests run, 0 failures (`test_average_resampling_ignores_nodata_and_preserves_empty_cells`, `test_block_assignment_uses_projected_5km_cells`, `test_spatial_folds_never_split_a_block`).
- Isolated local PostGIS (`postgis/postgis:16-3.4`) migrations and RLS checks: `uhims_fresh` migrated clean V1–V10; `uhims_upgrade` migrated V1–V6, accepted `seed.sql`, and upgraded cleanly through V7–V10; verified `uhims_app_test` sees 10 seeded locations and can insert readings/reports while `uhims_denied_test` sees 0 locations.
- Maven CI suite (`mvn -B spotless:check verify -Duhims.supabase.integration=true -Duhims.integration.write=true -Duhims.local.postgis.integration=true`): Spotless clean, Checkstyle 0 violations, Surefire 56 tests run (0 failures, 0 errors, 0 skipped, including `AuthServiceTest.concurrentGuessesCannotPassThePerAccountLockoutThreshold`, `HeatSignalDialTest`, `LocationDAOLocalPostgisIntegrationTest`, and `SupabaseIntegrationTest`), and JaCoCo coverage check passed (67 classes analyzed).
- JavaFX smoke test against isolated local PostGIS (`2025-08-15` seed, `2025-08-16` manual `Morning`/`Afternoon`/`Night`, `2025-08-17` empty date, and `admin` vs. `analyst` accounts): verified login/error feedback, date and time-slot summary updates, role-gated controls, responsive `FlowPane` toolbar without button truncation, `HeatSignalDial` accessible readout and rendering, and staggered summary-card fade/translate animations settling cleanly (`opacity=1.00`, `translateY=0.00`).
- Follow-up visual QA found JavaFX Modena's `.text-input` rule overrode the inherited prompt color on the unfocused password field; the prompt color is now set directly on `.text-field` and `.password-field`. Final verification on `43cf6ae` confirmed both login prompts are crisp and legible and re-passed the Python suite (3/3), isolated PostGIS migrations/grants/RLS, full Maven CI suite (56/56, 0 skipped; Spotless/Checkstyle/JaCoCo clean), and JavaFX smoke test across date/time-slot changes and admin/read-only roles.

## Iteration 21 — Bengaluru field-atlas visual refresh

- Status: DONE.
- Replaced the generic dark/slate JavaFX palette with warm survey-paper surfaces, forest-green masthead, brick-red analysis accent, serif editorial headings, straighter panel edges, and more readable field labels. Updated the login copy and branded masthead around the Bengaluru field-atlas identity.
- Reworked the embedded Leaflet map controls to use the same paper-and-forest palette and a normal light basemap; updated trend-chart series colors for readable contrast on light plots.
- Fixed two light-theme contrast issues found during desktop visual QA: removed the global `.text { -fx-fill: -uh-ink; }` override in `src/main/resources/ui/theme.css` (which forced dark text onto the dark forest-green `.app-header`, `.chip`, and `.button.primary` / `.button:default` controls), and updated the background arc track and `"UHI"` label colors in `src/main/java/com/uhims/ui/HeatSignalDial.java` to dark botanical ink (`Color.rgb(28, 53, 47, ...)`).
- Verification: `git diff --check` clean; Python analysis tests passed (3/3); isolated `postgis/postgis:16-3.4` clean V1–V10 and V6→V10 upgrade migrations, seed, grants, and RLS checks passed; `mvn -B spotless:check verify -Duhims.supabase.integration=true -Duhims.integration.write=true -Duhims.local.postgis.integration=true` passed (Spotless clean, Checkstyle 0 violations, 56 tests run, 0 failures, 0 skipped, JaCoCo 67 classes passed); JavaFX desktop smoke test confirmed legible masthead/chip/primary-button contrast, readable dial track and `"UHI"` readout, light-theme `Day vs night` plot, date/slot updates, and admin vs. read-only controls.

## Iteration 2 details

- Status: DONE.
- Files changed for T2: `src/main/java/com/uhims/service/HeatCalculatorService.java`, `src/test/java/com/uhims/service/HeatCalculatorServiceTest.java`, `PROGRESS.md`.
- Removed the fallback that reused a prior non-future reference observation from outside the selected observation period. The 30-minute time-matched reference rule remains the only way to produce UHI when urban measurements are present.
- Regression verification: `referenceFromAnotherObservationPeriodIsNotUsedAsFallback` first failed against the old behavior (baseline was 24 °C), then passed after removal. The out-of-tolerance test also confirms unavailable UHI/priority and a matching warning.
- Final verification: `mvn -B spotless:apply spotless:check test` passed with 36 tests, 0 failures, 0 errors, and 3 skipped database integration tests.
- Next task: T3 — exclude reference sites from scored baseline results.

