# Analysis workflow

1. Install the pinned environment from the repository root: `python -m pip install -r analysis/requirements.txt`.
2. Put the two pixel/site CSVs and predictor/LST GeoTIFFs in `data/real/`. This repository's current input is the Landsat 9 scene listed in `data/real/acquisition_metadata.json`; its metadata were transcribed from the supplied Planetary Computer console log and were not independently re-queried. Configure a real sensor CSV using [sensor_measurements_template.csv](sensor_measurements_template.csv); remove all example rows before claiming pilot validation.
3. From the repository root run:

   ```sh
   python analysis/train_city_lst.py --pixels data/real/bengaluru_pixel_training_samples.csv \
     --rasters data/real/bengaluru_predictors_30m.tif --lst-raster data/real/bengaluru_lst_c.tif \
     --sites data/real/bengaluru_site_validation_samples.csv \
     --sensor data/sensor_measurements.csv --out outputs/real
   ```

4. Read `outputs/real/metrics.json`, `outputs/real/importance.csv`, `outputs/real/pilot_validation.json`, and the generated raster/plot files. For inputs finer than 100 m, continuous predictors and LST are averaged onto an aligned 100 m grid; coarser synthetic inputs remain at native support. ST_QA is retained as an uncertainty layer and excluded from production model features. Outputs are not evidence until generated from real exports; synthetic smoke-run outputs are labeled synthetic.

5. To expose the result in the desktop Leaflet map, run `python analysis/ward_zonal_stats.py` and then `python analysis/build_city_scale_app_assets.py`. This writes scene-level satellite/model means for the 243 repaired wards and bundles the rasters plus example-only site coordinates under `src/main/resources/map/`. These ward summaries are spatial context, not field measurements.

For a synthetic smoke test when GEE is unavailable, first ensure the required candidate boundary is present at `data/boundary/BBMP.geojson`, then run `python analysis/create_synthetic_smoke_data.py`. The helper applies the boundary mask after an in-memory geometry repair for test generation; it writes the repair/area-change caveat to `data/synthetic/DATASET_NOTICE.txt`. The original boundary is not changed. These generated 1 km rasters and all associated simulated site/sensor values are not Bengaluru observations.

The spatial-holdout R²/RMSE evaluates reconstruction of same-scene Landsat LST using 5 km blocks. It is not sensor validation and can be optimistic because predictors and target share the Landsat scene. The pilot scatter compares independent ground UHI with satellite LST anomaly at sites. With n=10, 95% intervals are broad; describe association as pilot-scale/suggestive and do not claim citywide accuracy. Sensor air temperature and satellite surface temperature are different quantities, so RMSE is withheld unless `measured_lst_c` is supplied, the measurements are commensurate, and this is confirmed by the user. This build has example site coordinates only; real field validation is skipped.
