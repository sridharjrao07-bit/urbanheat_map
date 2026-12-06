# 90-second demo script

**0–12 s — Scope.** “This demo uses one Landsat 9 Level-2 scene acquired on 2024-05-05. It maps satellite surface temperature and modelled spatial context; it does not show air temperature.” **Click:** open the offline demo and point to the acquisition banner.

**12–30 s — Map.** **Click:** toggle “Satellite LST” and “Modeled LST (RF)”; move the opacity slider. Point out that the ten displayed locations are examples, not field measurements.

**30–43 s — Validation.** **Show:** validation-skipped panel. “There are no real sensor observations in this build, so pilot validation was skipped.”

**43–60 s — Spatial holdout.** **Show:** real-data metrics. “With 5 km spatial blocks, the Random Forest scores R² 0.375 and RMSE 2.421 °C for same-scene Landsat LST reconstruction. The NDVI-only baseline scores R² 0.109; gradient boosting is the best tested model at R² 0.386. These are not independent field-accuracy estimates.”

**60–73 s — Model attribution.** **Show:** feature importance chart. “NDBI ranks highest in this model. This is model attribution, not a causal result, and a single scene cannot establish a citywide physical driver.”

**73–83 s — Sensitivity.** **Show:** additive NDVI +0.10 model-sensitivity layer. “This is a model sensitivity experiment, not a cooling forecast or a land-cover conversion.”

**83–90 s — Limits.** **Show:** limitations panel. Close: “What we deliberately did not do: train on the ten example sites, use random pixel splits, double-correct Landsat surface temperature, or present model sensitivity as a cooling forecast.”

**Recording status:** Script updated with the current real metrics; recording pending.
