# City-scale data inputs

The pipeline intentionally does not substitute example seed readings for observations. Before running it, prepare:

- An authoritative Bengaluru boundary as a GEE table asset. The supplied copy is `data/boundary/BBMP.geojson`; its source [DataMeet Bangalore folder](https://github.com/datameet/Municipal_Spatial_Data/tree/master/Bangalore) describes 243 BBMP wards from the 2022 delimitation, scraped from KSRSAC, under CC BY-SA 2.5 India. The supplied file has six invalid ward polygons; resolve these and confirm it matches the intended AOI before upload. See [boundary notes](../data/boundary/README.md) and [GEE setup](../gee/README.md).
- Confirmed monitored-site coordinates as a GEE table asset with `site_id`, `name`, `area_type`, `longitude`, `latitude` and (optionally) `is_reference` properties. The ten seed coordinates in `seed.sql` are illustrative only.
- A separate sensor CSV based on `analysis/sensor_measurements_template.csv`. Add actual timestamp, sensor type, measured UHI, baseline/reference definition, and (if directly measured) surface temperature. Ensure the Landsat overpass and sensor interval are sufficiently close for the intended comparison.
- A declared season/date interval and cloud threshold. The GEE script exports a median composite over that interval; changing dates changes the product and validation context.

Earth Engine and Drive require an authenticated account and a configured project. The script creates export tasks but cannot start them automatically. Review the boundary, map layers, scene count, cloud mask, and export task status in the Code Editor before downloading outputs.

Run the RF using pixel-level samples from GEE for fitting. Keep ground sensor observations completely out of fitting and hyperparameter selection. Version the downloaded data, `metrics.json`, input configuration, and package environment with any reported result.

The static browser package is generated as `outputs/offline_demo.html` by `analysis/train_city_lst.py` after valid rasters and site/sensor CSVs exist. It inlines the charts and map PNGs and uses no Java, database connection, network tiles, or internet connection. The Leaflet integration for the application's local Leaflet library is in `src/main/resources/map/city-scale-overlay.js`.
