# 90-second demo script

**0:00–0:15 — Problem.** “This is a city-scale Landsat surface-temperature reconstruction for Bengaluru. The acquisition record identifies Planetary Computer scene LC09_L2SP_144051_20240505_02_T1, acquired 2024-05-05 with 0.02% scene cloud cover.” **Show:** demo banner.

**0:15–0:35 — Map.** **Click:** toggle “Satellite LST” and “Modeled LST (RF)”; move the opacity slider. “The ten markers are seed-site coordinates for demonstration only. They are not field observations.”

**0:35–0:55 — RF versus NDVI.** **Show:** baseline table. “With 5 km spatial blocks and seed 20261202, RF R² is 0.301 and RMSE is 2.562 °C. NDVI-only R² is 0.071 and RMSE is 2.952 °C. RF leads by 0.229 R². The city-mean baseline R² is -0.033 and RMSE is 3.114 °C.”

**0:55–1:15 — Limitations.** **Show:** validation-skipped panel and limitations. “No field sensor validation ran. The ten site rows are examples. The acquisition log reported a QA_PIXEL NaN cast warning; the script now excludes non-finite QA values, but the archived rasters were not regenerated. Model attribution is not causal, and the NDVI perturbation is model sensitivity, not a cooling forecast.”

**1:15–1:30 — Next step.** “Verify the saved QA mask against a regenerated export, then collect real field measurements. What we deliberately did not do: train on the ten sites or use random pixel splits.”

**Recording status:** Script updated with real numbers; recording pending. No recording file exists.
