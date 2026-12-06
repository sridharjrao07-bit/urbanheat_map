# Analysis workflow

1. Install the pinned environment from the repository root: `python -m pip install -r analysis/requirements.txt`.
2. Run the Earth Engine script and download the two CSV tables and two GeoTIFFs to `data/`. Configure a real sensor CSV using [sensor_measurements_template.csv](sensor_measurements_template.csv); remove example rows and set `is_example=false`.
3. From the repository root run:

   ```sh
   python analysis/train_city_lst.py --pixels data/bengaluru_pixel_training_samples.csv \
     --rasters data/bengaluru_predictors_30m.tif --lst-raster data/bengaluru_lst_c.tif \
     --sites data/bengaluru_site_validation_samples.csv \
     --sensor data/sensor_measurements.csv --out outputs
   ```

4. Read `outputs/metrics.json`, `outputs/importance.csv`, `outputs/pilot_validation.json`, and the generated raster/plot files. Outputs are not evidence until generated from real exports; synthetic smoke-run outputs are labeled synthetic.

For a synthetic smoke test when GEE is unavailable, first ensure the required candidate boundary is present at `data/boundary/BBMP.geojson`, then run `python analysis/create_synthetic_smoke_data.py`. The helper applies the boundary mask after an in-memory geometry repair for test generation; it writes the repair/area-change caveat to `data/synthetic/DATASET_NOTICE.txt`. The original boundary is not changed. These generated 1 km rasters and all associated simulated site/sensor values are not Bengaluru observations.

The spatial-holdout R²/RMSE evaluates pixel-level reconstruction of same-scene Landsat LST using 5 km blocks. It is not sensor validation and can be optimistic because predictors and target share the Landsat scene. The pilot scatter compares independent ground UHI with satellite LST anomaly at the sites. With n=10, 95% intervals are broad; describe association as pilot-scale/suggestive and do not claim citywide accuracy. Sensor air temperature and satellite surface temperature are different quantities, so RMSE is withheld unless `measured_lst_c` is supplied and commensurability is confirmed.
