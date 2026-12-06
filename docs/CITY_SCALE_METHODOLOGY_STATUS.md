# City-scale UHI pipeline status

This project's methodology document describes a pipeline. This status report states what of that pipeline actually runs today.

| Task | Status | Note |
|---|---|---|
| T1 Albedo and boundary | Complete | Liang OLI B2/B4/B5/B6/B7 formula corrected; dissolved BBMP boundary is one valid EPSG:32643 feature. |
| T2 Planetary Computer acquisition | Complete | User supplied STAC candidate and acquisition logs for scene LC09_L2SP_144051_20240505_02_T1; file sizes match all four archived outputs. QA cast warning is recorded below. |
| T3 Training and metrics | Complete | Pipeline exited 0 on 8,000 scene-derived pixel rows with 5 km GroupKFold and seed 20261202; metrics are in outputs/real/metrics.json. |
| T4 Baseline comparison | Complete | Real scene row and synthetic smoke-test row are in docs/RF_VS_NDVI_BASELINE.md. |
| T5 Sensor decision | Complete | No field sensor data; pilot validation skipped with the required message. |
| T6 Demo and README | Complete | Demo verified via `python -m http.server`: banner, both overlays, ten markers, validation-skipped panel, feature-importance chart, and collapsible synthetic section all render. DevTools Network panel confirms zero external requests. |
| T7 Screenshots | Complete | Captured `d1_acquisition.png` (plus `d1_acquisition.txt`), `d8_offline_demo.png`, `d8_offline_network.png`, and `rf_vs_ndvi_table.png` in `docs/screenshots/`. |
| T8 Video script | Partial | Script updated with scene metrics and caveats; recording pending. |

Albedo formula corrected to Liang OLI coefficients using B2, B4, B5, B6, B7; previous B2–B6 form was incorrect.

Ground validation: pipeline wired and tested on synthetic held-out sites. No field sensor data was collected in this build cycle. The 10-site comparison slot accepts real measurements via analysis/sensor_measurements.csv; the field campaign is the immediate next step.

## Real vs synthetic

| Run | RF 5 km holdout R² / RMSE °C | NDVI-only R² / RMSE °C | City-mean R² / RMSE °C | Outcome |
|---|---:|---:|---:|---|
| Synthetic smoke test | 0.861 / 0.774 | 0.877 / 0.728 | -0.107 / 2.185 | NDVI-only; synthetic LST target is approximately linear in NDVI. |
| Real Bengaluru — Planetary Computer scene LC09_L2SP_144051_20240505_02_T1 | 0.301 / 2.562 | 0.071 / 2.952 | -0.033 / 3.114 | RF wins by ΔR² 0.229. |

The supplied acquisition transcript reports the scene date as 2024-05-05, cloud cover 0.02%, and 784,066 valid pixels. The four output file sizes match the files in data/real/. The transcript also reports `RuntimeWarning: invalid value encountered in cast` at QA_PIXEL conversion to uint16. The acquisition script now marks non-finite QA values invalid before casting; the supplied scene rasters were not regenerated after this code correction. The ten site rows are examples only, and pilot validation was skipped.
