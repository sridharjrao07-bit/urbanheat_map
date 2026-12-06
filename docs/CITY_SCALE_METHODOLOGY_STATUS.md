# City-scale UHI pipeline status

This project's methodology document describes a pipeline. This status report states what of that pipeline actually runs today.

| Task | Status | Note |
|---|---|---|
| T1 Albedo and boundary | Complete | Liang OLI B2/B4/B5/B6/B7 formula corrected; dissolved BBMP boundary is one valid EPSG:32643 feature. |
| T2 Planetary Computer acquisition | Partial | The local Planetary Computer scene assets and console transcript were supplied; this is neither a GEE export nor the task's EarthExplorer path. Catalog metadata were not independently re-queried. |
| T3 Training and metrics | Complete | Re-run exited 0 with 8,000 pixels, 100 m training support, 5 km spatial GroupKFold and seed 20261202; real scores are recorded below and in outputs/real/metrics.json. |
| T4 Baseline comparison | Complete | Real and regenerated synthetic results plus linear and gradient-boosting baselines are in docs/RF_VS_NDVI_BASELINE.md. |
| T5 Sensor decision | Complete | No field sensor data; pilot validation skipped with the required message. |
| T6 Demo and README | Partial | Regenerated offline demo and README from the 100 m-support run; updated browser/network screenshot verification is pending. |
| T7 Screenshots | Partial | Prior screenshots show the earlier 30 m metrics and need refresh against the current demo and baseline table. |
| T8 Video script | Partial | Updated script states current real metrics and limits; the demo recording is pending. |

Albedo formula corrected to Liang OLI coefficients using B2, B4, B5, B6, B7; previous B2–B6 form was incorrect.

Ground validation: pipeline wired and tested on synthetic held-out sites. No field sensor data was collected in this build cycle. The 10-site comparison slot accepts real measurements via analysis/sensor_measurements.csv; the field campaign is the immediate next step.

## Real vs synthetic

| Run | RF 5 km holdout R² / RMSE °C | NDVI-only R² / RMSE °C | City-mean R² / RMSE °C | Outcome |
|---|---:|---:|---:|---|
| Synthetic smoke test | 0.861 / 0.774 | 0.877 / 0.728 | -0.107 / 2.185 | NDVI-only; the generator has multiple terms, with NDVI the largest explicit coefficient. |
| Real Bengaluru — Landsat 9 scene LC09_L2SP_144051_20240505_02_T1, ~100 m support | 0.375 / 2.421 | 0.109 / 2.891 | -0.029 / 3.106 | Gradient boosting is best tested (R² 0.386); RF exceeds NDVI-only by ΔR² 0.266. |

The real RF uses NDVI, NDBI, NDWI, albedo, and built_intensity; ST_QA is excluded from predictors. Model attribution ranks NDBI highest (0.497) and NDVI at 0.101. Gradient boosting scores R² 0.386 / RMSE 2.400 °C, a 0.011 R² increase over RF. Pilot validation was skipped. These metrics use 100 m area-averaged Landsat pixels and remain same-scene reconstruction scores, not field accuracy.

The supplied acquisition transcript reports the scene date as 2024-05-05, cloud cover 0.02%, and 784,066 valid pixels. The four output file sizes match the files in data/real/. The transcript also reports `RuntimeWarning: invalid value encountered in cast` at QA_PIXEL conversion to uint16. The acquisition script now marks non-finite QA values invalid before casting; the supplied scene rasters were not regenerated after this code correction. The ten site rows are examples only, and pilot validation was skipped.
