# Bengaluru city-scale heat mapping methodology

> **Pipeline status:** methodology and code are specified; GEE assets, real sensor data, export tasks, and empirical outputs are pending. This is a reproducible workflow plan, not a completed citywide analysis. See [TODO.md](../TODO.md) and [gee/README.md](../gee/README.md) for setup status.

## Purpose and evidence boundary

The map combines a Landsat surface-temperature layer, a Random Forest (RF) spectral-to-LST model, and independent ground-site comparisons. Ground measurements remain the truth for the instrument and quantity actually measured. Satellite land surface temperature (LST) supplies spatial context; it is not a direct measurement of near-surface air temperature. The project seed data and the ten coordinates in `seed.sql` are explicitly illustrative examples, not measurements. Replace them with confirmed site metadata and observations before reporting validation statistics.

The workflow is reproducible once an analyst supplies the Bengaluru boundary, confirmed site coordinates, acquisition period, Earth Engine project, and sensor data. GEE exports are not included because no boundary/site asset, authenticated Earth Engine project, or real sensor export was supplied with this request.

## Hybrid architecture

1. **Satellite backbone:** cloud and shadow masked Landsat 8/9 Collection 2 Level-2 surface temperature plus optical predictors (NDVI, NDBI, NDWI, broadband albedo approximation, built-up index contrast, and SR bands). GEE exports a 30 m analysis grid, but Landsat 8/9 TIRS thermal native resolution is approximately 100 m and is resampled to that grid. The demo display aggregates to 100 m and labels this support; a 30 m grid is not independent 30 m thermal detail.
2. **RF attribution and prediction:** thousands of pixel samples learn the same-scene relationship between optical/urban predictors and the USGS LST product. RF represents nonlinear interactions and does not require linearity or predictor scaling. It is a compact baseline, gives impurity-based feature-importance summaries, and is easy to apply to every valid pixel. Its predicted raster is a learned reconstruction/downstream surface, not additional independent thermal observations. With only ten field sites, fitting a multivariable RF to those sites would be invalid; the ten sites are held out for validation.
3. **Ground validation:** compare satellite pixel LST anomalies (pixel minus city composite mean) with measured ground UHI at the ten sites. Report Pearson *r*, Spearman *rho*, sample size, acquisition timing, and sensor metadata. This is pilot-scale validation (n=10), not full-city independent validation. If sensors measure air temperature, do not call the satellite-vs-sensor difference an LST RMSE. RMSE against sensors is reported only when measured and predicted quantities are commensurate (e.g. both surface temperature, or a separately justified air-temperature model).

The feature importance chart is descriptive model attribution. Correlated indices can divide or exchange importance, impurity importance can favor variables with many split opportunities, and neither importance nor one-feature-at-a-time perturbation identifies causation. A vegetation scenario is therefore called a *model sensitivity*, never a cooling forecast or causal effect.

## What this project contributes

- A versioned workflow for city-scale Landsat LST mapping with a pixel-level spectral reconstruction and a separate pilot ground-site comparison.
- Spatially blocked evaluation at 2, 5, and 10 km to expose how spatial leakage affects results, instead of relying on random pixel splits.
- A documented decision not to fit multivariable ML to ten ground sites. RF predicts the Landsat LST product from same-scene predictors; it is a raster reconstruction layer, not a field-temperature model.
- Code to generate a self-contained offline Leaflet demo and 90-second walkthrough after real inputs are available. No populated offline demo or empirical chart is committed yet because the required data do not exist in this workspace.

These are workflow and implementation contributions, not claims that a validated citywide product has already been produced.

## Algorithm selection and justification

| Method | Strengths | Weaknesses with sparse, heterogeneous Bengaluru sites | Role here |
| --- | --- | --- | --- |
| IDW | Simple, transparent, deterministic; useful baseline for a smoothly varying point variable. | Distance-only weighting ignores lakes, parks, built form, monsoon state and barriers; one of ten points can dominate nearby areas; produces artificial smoothness outside support. | Not used to create citywide heat from ten sites. |
| Ordinary Kriging | Models spatial autocorrelation and provides prediction variance when a suitable variogram is supported by data. | Ten clustered/heterogeneous points are insufficient for a stable variogram in many cases; stationarity assumptions and edge extrapolation are problematic. | A future residual model only after denser, representative observations. |
| Regression Kriging | Uses covariates for broad gradients and kriges spatially structured residuals; can perform very well with a dense, representative network. | Needs defensible covariates plus enough stations to fit regression and residual variogram; performance does not transfer automatically across city, variable, season, or support. | Guangzhou is a useful benchmark, not a Bengaluru expectation: a study using 321 meteorological stations reported regression kriging RMSE 0.92 °C, R² 0.959 for hourly air temperature. |
| Spline | Smooth surface, low setup cost; suitable for gently varying fields with adequate point coverage. | Overshoots between sharp land-cover boundaries, has no physical covariate model, and can imply unsupported precision in sparse urban data. | Not used for citywide mapping. |
| Random Forest | Captures nonlinear interactions, tolerates mixed scales, handles tabular indices, and supports useful though noncausal importance summaries. | Can reproduce training distribution while smoothing extremes; spatial leakage inflates random-pixel validation; extrapolates poorly beyond the training domain; impurity importance is biased/unstable with correlated predictors. | Recommended first attribution model; train on spatially blocked pixel samples, reserve all field sites, and report modest validation honestly. |
| XGBoost | Strong regularized gradient boosting; often competitive on tabular data and can model nonlinear effects. | More tuning-sensitive, less transparent, can overfit spatially autocorrelated pixel samples, and adds limited value before sound split design and inputs exist. | Candidate comparison after an RF baseline; not a remedy for ten ground samples. |

### Reported performance context

The requested RF range of roughly R² 0.54–0.64 is a sensible *modest-performance planning range*, but should not be represented as a verified Bengaluru benchmark. Sussman, Dai and Roundy's Bengaluru study used MODIS LST and ERA5 across 2003–2018 and reports seasonal/time-of-day RF R² values around 0.77–0.90 (and substantially different values for its MLR comparator). Those time-series/model results are not directly comparable to a ten-site, Landsat-pixel, spatial-holdout pilot. The 2024 Bengaluru LST study reports that ANN outperformed RF but its abstract does not give an RF-specific R². A Bengaluru-focused vegetation perturbation study by Sussman, Dai and Zhou instead supplies local process evidence: WRF/urban-canopy experiments found increased vegetation associated with lower urban LST, with effects depending on season and day/night period. These are different tasks and datasets; do not transfer their scores to this project. A Varanasi Landsat study reports untuned RF R² around 0.54–0.60 and tuned seasonal averages around 0.65–0.72; it illustrates moderate performance in another heterogeneous Indian city, but is not Bengaluru evidence.

The Guangzhou benchmark (0.92 °C RMSE, R² 0.959) used 321 stations and predicted *air temperature*. Its density, target, predictors, climate, and validation design differ from this ten-site Bengaluru pilot, so it demonstrates what a rich station network and regression kriging may achieve, not a target that can be promised here.

## Results status

There are no empirical Bengaluru results yet. GEE has not been run because the project ID, authoritative boundary/site assets, Drive exports, and real sensor measurements are unavailable here. Do not quote the planning range as a result. On execution, `metrics.json` reports RF, city-mean, and NDVI-only linear baseline R²/RMSE; `spatial_block_sensitivity.csv` compares 2/5/10 km blocks; `validation_metrics.json` reports pilot correlations and confidence intervals. Ten-site correlation does not establish citywide accuracy.

## Method choices and alternatives

- **Why RF rather than a GAM?** RF is a nonlinear tabular baseline that handles interactions without feature scaling. A GAM could be a useful smooth, interpretable comparator with enough independent spatial blocks. Ten sites cannot support a meaningful model bake-off; pixel fitting here is spectral reconstruction and does not establish RF as best for ground air temperature.
- **Why Landsat rather than MODIS alone?** Landsat thermal support is approximately 100 m (resampled to a 30 m grid), more useful for intra-urban patterns than MODIS LST at roughly 1 km. MODIS offers more frequent observations and is a future temporal-context layer.
- **Why 5 km blocks?** It is a pragmatic initial separation scale to reduce nearby-pixel leakage while retaining enough blocks. It is not a measured heat footprint. The code also evaluates 2 km and 10 km; future work should estimate residual autocorrelation and predeclare the block size.

## Standard UHI workflow

Conventional Landsat thermal-band processing starts with radiance/brightness temperature from the thermal band, applies atmospheric and surface-emissivity correction (commonly NDVI-derived emissivity in a simplified workflow), and converts the result to LST. The GEE implementation here uses the USGS Landsat Collection 2 Level-2 `ST_B10` product, whose single-channel surface-temperature retrieval already incorporates emissivity and atmospheric inputs. It calculates NDVI as a predictor and records `ST_QA` uncertainty. It deliberately does **not** apply a second NDVI emissivity correction to `ST_B10`, which would double-correct the surface temperature. If an analyst needs to reproduce a separate NDVI-emissivity formula for a methods comparison, use Level-1 thermal radiance/TOA and document atmospheric inputs, constants, emissivity formula, masks, and uncertainty separately; do not label that output as this Level-2 product.

Indices are calculated from scaled Level-2 surface reflectance. Albedo uses a Landsat OLI broadband approximation and should be called an estimate. `built_intensity = NDBI - NDVI` is a relative index contrast, not a built-up fraction or a land-cover classification. All exports share a projected 30 m grid (EPSG:32643); 30 m grid spacing does not upgrade the thermal sensor's effective detail.

## Validation and split design

`gee/bengaluru_lst_pipeline.js` exports seeded pixel samples while excluding the heuristic water class NDWI > 0.3 from RF training; it separately samples all configured sensor coordinates. Raw Landsat LST retains water. Python masks RF predictions at NDWI > 0.3 because this region is outside its training domain. The threshold is heuristic: review it against authoritative water geometry, especially Bellandur, Ulsoor, and Hebbal lakes. The 5 km primary split is pragmatic, not a measured thermal footprint. The script also evaluates 2 and 10 km block alternatives. RF, city-mean and NDVI-only linear baseline scores are reported. The pixel scores assess reproduction of the same-scene Landsat target, not field accuracy. The per-pixel across-tree standard-deviation GeoTIFF indicates ensemble spread, not calibrated uncertainty or total measurement error. No sensor coordinates enter fitting or tuning.

Satellite LST anomaly is computed as site-pixel LST minus the valid-pixel city mean. Ground UHI must use the sensor program's predeclared reference/baseline. Landsat 8/9 typically overpasses Bengaluru around 10:15–10:30 local time; measurements should be within ±30 minutes for an instantaneous comparison. Otherwise label it same-day, not same-instant, and discuss diurnal mismatch. Pearson's Fisher-z 95% interval and a seeded paired-bootstrap Spearman 95% interval are reported; with n=10, expect wide intervals. Describe correlation as suggestive agreement consistent with a hypothesis, not strong correlation or citywide accuracy. RMSE is withheld unless `measured_lst_c` is supplied; verify target, time, and footprint comparability. Air-temperature UHI and surface temperature are different quantities.

## Sensitivity and scenario analysis

The Python script multiplies each predictor in turn by 0.8 and 1.2, clips normalized indices to valid ranges, then re-predicts LST. It records spatial effects; NDVI +20% also produces a map. A uniform NDVI change can create physically inconsistent combinations with albedo/NDBI; this is a model sensitivity probe, not a land-cover simulation. The Bengaluru vegetation study motivates this analysis but uses WRF/urban canopy physics; its magnitudes cannot calibrate RF sensitivity.

## Limitations

- City heterogeneity, sensor mismatch, clouds, seasonal composition, and proxy limitations mean modest RF R² (approximately 0.55–0.64 is a planning expectation, not a project result) is plausible and should be reported without smoothing away error.
- Ten ground points validate a pilot only; they do not establish the accuracy of every city pixel.
- Satellite LST is radiometric surface temperature, not air temperature or human heat exposure.
- Pixel RF is a correlational spectral reconstruction, not causal attribution. Feature importance and NDVI perturbation are not intervention effects.
- Landsat thermal data are coarser in native support than the 30 m output grid; clouds, emissivity, atmospheric correction, view time, and compositing affect the product.
- A seasonal/annual median combines dates and should not be interpreted as a simultaneous city snapshot. Restrict date range and season to match the question and sensor dates.
- The city boundary and monitored-site coordinates must be authoritative. The included database seed sites are examples only.

## Future work

- Add MODIS LST for temporal context while retaining Landsat for intra-urban spatial detail.
- Expand independent validation to at least 30 well-distributed ground sites and repeat across seasons.
- If the sensors measure air temperature, build a separately specified air-temperature model rather than treating LST as air temperature.
- Validate on a second, temporally independent Landsat scene and preserve a scene-level holdout.
- Compare spatial block sizes against empirical residual autocorrelation and assess interval calibration.

## Figures

The data-flow schematic is in [docs/figures/pipeline_architecture.svg](figures/pipeline_architecture.svg). Result maps/charts are generated from real data at run time; no mock temperature surface or placeholder validation plot is included.

## Reproduction

1. Follow [gee/README.md](../gee/README.md) to set up the Earth Engine project and upload an authoritative Bengaluru boundary and confirmed site CSV. Record asset IDs. Update paths/date interval/Drive folder, inspect scene, cloud, and water masks, then launch and record every export task ID.
2. Download `bengaluru_pixel_training_samples.csv`, `bengaluru_site_validation_samples.csv`, `bengaluru_predictors_30m.tif`, and `bengaluru_lst_c.tif` from Drive. Keep the source asset IDs, date window, task IDs, and export versions with the outputs.
3. Fill `analysis/sensor_measurements_template.csv` with independently observed values and measurement type; never use rows from `seed.sql` as observations.
4. Install `analysis/requirements.txt` in a pinned environment and run:

   ```sh
   python analysis/train_city_lst.py --pixels data/bengaluru_pixel_training_samples.csv \
     --rasters data/bengaluru_predictors_30m.tif --lst-raster data/bengaluru_lst_c.tif \
     --sites data/bengaluru_site_validation_samples.csv \
     --sensor data/sensor_measurements.csv --out outputs
   ```

5. Successful runs produce prediction/scenario/tree-spread GeoTIFFs, metrics and baseline comparisons, feature-importance chart, pilot scatter with intervals, 100 m display PNGs, `offline_demo.html`, and `video_script_90s.md`. These outputs do not exist until the pipeline is run. Archive inputs, package versions, asset IDs, and task IDs.

## Sources

- USGS, [Landsat Collection 2 Surface Temperature](https://www.usgs.gov/landsat-missions/landsat-collection-2-surface-temperature) and [Level-2 scale factors](https://www.usgs.gov/faqs/how-do-i-use-scale-factor-landsat-level-2-science-products).
- Google Earth Engine, [Landsat 8 Collection 2 Tier 1 Level-2 catalog](https://developers.google.com/earth-engine/datasets/catalog/LANDSAT_LC08_C02_T1_L2) and [Landsat 9 Collection 2 Tier 1 Level-2 catalog](https://developers.google.com/earth-engine/datasets/catalog/LANDSAT_LC09_C02_T1_L2).
- Sussman, H. S., Dai, A., & Zhou, L. (2025), [Quantifying the role of vegetation on urban heat over Bengaluru, India](https://doi.org/10.1007/s00704-024-05348-0), *Theoretical and Applied Climatology*, 156, 104.
- Sussman, H. S., Dai, A., & Roundy, P. E. (2021), [The controlling factors of urban heat in Bengaluru, India](https://doi.org/10.1016/j.uclim.2021.100881), *Urban Climate*, 38, 100881. Uses MODIS/ERA5 for city-scale seasonal/time-of-day analysis; not a ten-site Landsat pilot.
- Suthar et al. (2024), [Predicting land surface temperature and examining its relationship with air pollution and urban parameters in Bengaluru: A machine learning approach](https://doi.org/10.1016/j.uclim.2024.101830), *Urban Climate*, 53, 101830. The abstract identifies ANN as best among ANN, MLR, SVR, and RF; do not infer RF's specific score from the ANN result.
- Yang et al. (2023), [Machine learning-assisted mapping of city-scale air temperature: Using sparse meteorological data for urban climate modeling and adaptation](https://doi.org/10.1016/j.buildenv.2023.110211), *Building and Environment*, 234, 110211. Guangzhou comparison; 321 stations; air-temperature task.
- Tomlinson et al. (2011), [Remote sensing land surface temperature for meteorology and climatology: a review](https://doi.org/10.1002/met.287), *Meteorological Applications*.
- Mishra et al. (2025), [Improving the Prediction of Land Surface Temperature Using Hyperparameter-Tuned Machine Learning Algorithms](https://doi.org/10.3390/atmos16111295), *Atmosphere*. Study area is Varanasi, not Bengaluru; included only as context for moderate RF performance and seasonal variation.

**Citation audit:** DOI metadata was checked against publisher/journal records. The former Guangzhou article number (`110237`) was incorrect; it is `110211`. The former Tomlinson DOI pointed to an unrelated forest LiDAR article and has been replaced. The Varanasi article authors are Mishra et al., not Zia et al.
