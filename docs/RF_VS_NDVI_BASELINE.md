# Random Forest and Baseline Comparison

All results below use deterministic 5 km spatial GroupKFold cross-validation (seed 20261202). Real-scene predictors and LST were area-averaged from the 30 m export grid to an approximately 100 m grid before sampling and training. This aggregation addresses the coarser native thermal support; it does not create new spatial detail. The real-data metrics describe same-scene LST reconstruction, not air-temperature accuracy or independent field validation.

| Dataset | RF R² | RF RMSE (°C) | Linear all predictors R² | Linear all predictors RMSE (°C) | Gradient boosting R² | Gradient boosting RMSE (°C) | NDVI-only R² | NDVI-only RMSE (°C) | City-mean R² | City-mean RMSE (°C) | Best tested model |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---|
| Synthetic smoke test | 0.861 | 0.774 | 0.868 | 0.755 | 0.860 | 0.778 | 0.877 | 0.728 | -0.107 | 2.185 | NDVI-only |
| Real Bengaluru, LC09_L2SP_144051_20240505_02_T1 | 0.375 | 2.421 | 0.370 | 2.430 | 0.386 | 2.400 | 0.109 | 2.891 | -0.029 | 3.106 | Gradient boosting |

The NDVI-only linear baseline beats the RF on the synthetic smoke test by 0.016 R². The checked-in generator does not define a purely linear-in-NDVI target: it combines NDVI, NDBI, NDWI, albedo, a spatial sine term, and noise. NDVI has the largest explicit coefficient, while several derived predictors are strongly correlated, so a one-variable linear projection can score well on this small synthetic fixture. The measured comparison is reported as generated; the fixture was not changed to favor either model.

On the real single-scene run, RF exceeds the NDVI-only baseline by 0.266 R² (0.375 vs 0.109), while the fixed gradient-boosting baseline scores 0.011 R² higher than RF (0.386 vs 0.375; RMSE improves by 0.021 °C). No hyperparameters were selected against these holdout folds. NDBI has the largest RF feature importance (0.497) and NDVI is 0.101; this is model attribution, not causal evidence. Bengaluru research has reported vegetation as a leading factor for its specific long-term MODIS/ERA5 seasonal analysis ([Sussman et al., 2021](https://doi.org/10.1016/j.uclim.2021.100881)) and later vegetation analysis ([Sussman, Dai & Zhou, 2025](https://doi.org/10.1007/s00704-024-05348-0)). Those studies use different periods, sensors, scales, and methods; they do not establish what should rank highest in this single-scene Landsat model. The NDBI result is therefore reported as observed, without claiming agreement with or contradiction of those studies.

A single-feature baseline outperforming an 11-feature ensemble is a legitimate finding, not a failure. It is reported because model selection must be evidence-driven.
