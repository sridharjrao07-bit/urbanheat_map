# 90-second demo script

**0–15 s — Scope.** “This is a synthetic smoke-test, not Bengaluru results. The workflow keeps satellite surface temperature and ground measurements distinct.” **Click:** open the offline demo banner.

**15–35 s — Map.** **Click:** toggle “Satellite LST” and “Modeled LST (RF)”; move the opacity slider. Point to the ten simulated site markers and read one tooltip. The synthetic source grid is 1 km; its display PNG contains no real thermal detail.

**35–55 s — Validation.** **Show:** pilot scatter placeholder. “Validation skipped: no real sensor data supplied. Pixel-level metrics only.”

**55–70 s — Prediction.** **Show:** spatial-block metrics. “The 5 km spatial holdout scores same-scene Landsat reconstruction. Synthetic-smoke-test R²=0.301, RMSE=2.562 °C; this is not a Bengaluru result or independent ground validation.”

**70–82 s — Attribution and sensitivity.** **Show:** model attribution chart, then NDVI +20% model-sensitivity map. “Attribution is not causal; this perturbation is not a cooling forecast.”

**82–90 s — Limits.** **Show:** limitations panel. Close: “What we deliberately did not do: train on the ten sites, use random pixel splits, double-correct Landsat surface temperature, or present a model perturbation as a cooling forecast.”
