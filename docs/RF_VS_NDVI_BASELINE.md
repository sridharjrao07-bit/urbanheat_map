# Random Forest vs NDVI-only baseline

| Dataset | RF R² | RF RMSE (°C) | NDVI-only R² | NDVI-only RMSE (°C) | City-mean R² | Winner |
|---|---:|---:|---:|---:|---:|---|
| Synthetic smoke test | 0.861 | 0.774 | 0.877 | 0.728 | -0.107 | NDVI-only |
| Real Bengaluru — Planetary Computer, LC09_L2SP_144051_20240505_02_T1 | 0.301 | 2.562 | 0.071 | 2.952 | -0.033 | RF (ΔR²=0.229) |

The NDVI-only baseline wins the synthetic smoke test because the synthetic generator constructs LST approximately linearly in NDVI. A one-feature linear model can recover that simple target; the extra predictors and nonlinear RF do not guarantee improvement. These values describe only the synthetic fixture and are not Bengaluru results.

Prior Bengaluru studies provide context for testing vegetation predictors, not evidence about this unrun model. Sussman et al. (2021) report vegetation as a primary control on urban heat in Bengaluru ([DOI 10.1016/j.uclim.2021.100881](https://doi.org/10.1016/j.uclim.2021.100881)). Sussman, Dai, and Zhou (2025) find that modeled increases in vegetation were associated with lower urban LST ([DOI 10.1007/s00704-024-05348-0](https://doi.org/10.1007/s00704-024-05348-0)). Neither citation substitutes for a real local holdout comparison. On the Planetary Computer scene identified in the supplied acquisition transcript, RF wins over the NDVI-only baseline by 0.229 R². The real run used the six scene-provided raster predictors (including ST_QA), while the synthetic legacy run used eleven predictors, so their model configurations differ. The acquisition transcript reported a QA_PIXEL NaN-to-uint16 cast warning; the acquisition script was corrected to exclude non-finite QA values, but these saved rasters were not regenerated.

On Planetary Computer scene LC09_L2SP_144051_20240505_02_T1, the six-feature RF outperforms the NDVI-only baseline by 0.229 R² (0.301 versus 0.071); no field validation was available.


Scene: LC09_L2SP_144051_20240505_02_T1, acquired 2024-05-05, cloud 0.02%.
