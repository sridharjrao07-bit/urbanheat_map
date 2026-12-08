# Repository Fix Backlog

One task is completed per iteration. Evidence records the exact verification performed.

| ID | Status | Evidence |
|---|---|---|
| F1 | DONE | Added `planetary-computer==1.0.0` and `pystac-client==0.9.1`. Clean-venv `pip install -i https://mirrors.aliyun.com/pypi/simple/ --trusted-host mirrors.aliyun.com -r analysis/requirements.txt`: success; `pip check`: “No broken requirements found”; STAC import check: PASS; Python unittest command: 3 tests, OK. |
| F2 | DONE | Added `analysis/landsat_common.py`; both Landsat scripts use its shared SR/ST/ST_QA scales, bits 0–5 mask, indices, Liang albedo, and built_intensity. `python -m unittest discover -s analysis/tests -t . -v`: 10 tests, OK; direct and `-m` `--help` checks for both scripts: all exit 0. |
| F3 | DONE | Both Landsat scripts now project using each input boundary's declared CRS and reject undefined CRS. File-based EPSG:4326 and EPSG:32643 GeoPackage tests pass. `python -m unittest discover -s analysis/tests -t . -v`: 12 tests, OK; direct and `-m` CLI help checks for both scripts: exit 0. |
| F4 | DONE | Added `--min-valid-coverage` (default 0.7), propagated through predictor and LST aggregation, and recorded threshold tags. Tests show one-of-four coverage becomes nodata and 75% coverage remains; end-to-end support fixture verifies predictor/LST masking. `python -m unittest discover -s analysis/tests -t . -v`: 15 tests, OK; CLI `--help` shows flag; `git diff --check`: pass. |
| F5 | DONE | Added early schema, sensor-example, and raster grid/transform validation before output directory creation; made package/direct imports work, hoisted prediction indexes, and removed the singleton spatial-block loop. `python -m unittest analysis.tests.test_train_city_lst -v`: 3 tests, OK; `python -m unittest discover -s analysis/tests -t . -v`: 18 tests, OK; direct and `-m` `--help`: exit 0. |
| F6 | DONE | Offline demo now formats current-run and synthetic comparison scores from their `metrics.json` files; acquisition banners tolerate absent scene/date/cloud fields and label incomplete metadata. Real pipeline verification command exited 0 and skipped pilot validation for example-only sensors. Regenerated `outputs/offline_demo.html` from the existing `outputs/real/` artifacts; it displays RF `0.375 / 2.421 °C`, NDVI-only `0.109 / 2.891 °C`, city mean `-0.029 / 3.106 °C`, and synthetic metrics from `outputs/synthetic/metrics.json`. `python -m unittest discover -s analysis/tests -t . -v`: 21 tests, OK; `git diff --check`: pass. |
| F7 | DONE | `TemperatureReading` now represents timestamps without enforcing the write-time policy; `ReadingDAO.add/addAll` reject future readings before opening a connection, and CSV import still reports future rows as row errors. Dashboard load runtime failures stop the slow-connection `PauseTransition` and log/report the failure. Added constructor, DAO no-connection, and timer-stop ordering tests. `mvn -B test -Duhims.supabase.integration=false`: BUILD SUCCESS, 59 tests, 0 failures/errors, 4 skipped; `mvn -q spotless:check`: pass. |
| F8 | DONE | `CollectionPane.save()` now rejects a null selected date as a normal input error, and background runtime failures are logged and surfaced with a clear status message. Added tests for null and valid date/time parsing plus runtime failure reporting. `mvn -B test -Duhims.supabase.integration=false`: BUILD SUCCESS, 62 tests, 0 failures/errors, 4 skipped; `mvn -q spotless:check`: pass. |
| F9 | DONE | `LocationDAO.save()` returns `executeUpdate()` count; the location editor warns and does not report success when an existing ID affects zero rows (missing or archived). Added DAO tests for zero-row and successful updates. `mvn -B test -Duhims.supabase.integration=false`: BUILD SUCCESS, 64 tests, 0 failures/errors, 4 skipped; `mvn -q spotless:check`: pass. |
| F10 | DONE | Dashboard connection messages now use neutral database wording. Renamed `SupabaseIntegrationTest` to `DatabaseIntegrationTest`, changed the opt-in flag to `uhims.database.integration`, and updated CI plus operations/demo documentation. Confirmed the renamed integration class is discovered (`mvn -Duhims.database.integration=false -Dtest=DatabaseIntegrationTest test`: 3 intentionally skipped); `mvn -B test -Duhims.database.integration=false`: BUILD SUCCESS, 64 tests, 0 failures/errors, 4 skipped; `mvn -q spotless:check`: pass. Historical FIXLOG/PROGRESS entries retain the exact old command names used during those past runs. |
| F11 | TODO | Correct README PDF claim and PROGRESS T13 note; update R² wording only after M1. |
| F12 | TODO | Align baseline label with paired urban readings; remove unused reference subquery only if behavior test passes. |
| S1 | TODO | DECISION: choose auth architecture A, B, or C; requires user decision. |
| S2 | TODO | Revoke desktop-role access to users.password_hash and verify login; add CI check. |
| S3 | TODO | Add actor to audit_log and test create/update/archive attribution. |
| S4 | TODO | DECISION: choose append-only reading correction schema; then implement UI and audit. |
| S5 | TODO | Add analyst provisioning CLI with password policy and tests. |
| S6 | TODO | Replace jBCrypt with maintained password hashing and legacy hash rehash support. |
| M1 | TODO | Add repeated spatial-CV stability analysis and confidence intervals; update headline claims only when supported. |
| M2 | TODO | Decide/report built_intensity treatment and use grouped permutation model attribution. |
| M3 | TODO | Add optional ST_QA masking and sensitivity report. |
| M4 | TODO | Offer raster-derived land-cover values as suggestions in Location editor, never automatic updates. |
| T1 | TODO | Add Dependabot ecosystems, Python CodeQL, pinned Action SHAs, and Ruff CI. |
| T2 | TODO | Raise JaCoCo thresholds after adding the specified service/UI tests. |
| T3 | TODO | DECISION: relocate history docs and choose binary asset strategy; do not delete data without approval. |
