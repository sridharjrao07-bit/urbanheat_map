# Google Earth Engine setup

Earth Engine asset IDs in this repository are placeholders; no real sensor measurements are included. A candidate BBMP ward boundary supplied by the user is present at `data/boundary/BBMP.geojson`; it has not been uploaded to Earth Engine.

GEE has not been configured for this repository. There is no project ID, uploaded boundary/site asset, Code Editor URL, or export task ID to report yet.

## Candidate BBMP boundary source

The [DataMeet Bangalore folder](https://github.com/datameet/Municipal_Spatial_Data/tree/master/Bangalore) describes `BBMP.geojson` as 243 BBMP wards from the 2022 delimitation, scraped from KSRSAC. Its stated license is [CC BY-SA 2.5 India](https://creativecommons.org/licenses/by-sa/2.5/in/). The supplied file is a candidate BBMP municipal boundary, not a site asset and not proof that the study's intended AOI is exactly BBMP.

Preflight of the supplied file found 243 EPSG:4326 Polygon features covering approximately 77.4599–77.7844° E and 12.8335–13.1426° N. Six ward polygons are invalid (four holes outside shell, two self-intersections). A Shapely `make_valid` check changes the summed projected ward area by about 1.85%, so this workflow does not silently repair or upload it. Inspect/reconcile those six wards and confirm the intended AOI first; preserve the source file and attribution/license details. Once approved, upload the reviewed GeoJSON as the boundary table asset. The analysis script dissolves all features through `FeatureCollection.geometry()`.

1. Sign in to the Google Earth Engine Code Editor and select the intended Cloud project. Record its project ID.
2. Upload an authoritative Bengaluru boundary table and a confirmed monitored-sites CSV as assets. Required site columns: `site_id,name,area_type,longitude,latitude`; `is_reference` is optional. Do not upload the illustrative `seed.sql` locations as measured truth.
3. Copy asset IDs into `bengaluru_lst_pipeline.js` for `boundaryAsset` and `sitesAsset`. Set the date interval, review the map/scene count, and inspect the NDWI > 0.3 water-screening result.
4. Run the script. Earth Engine creates Drive export tasks; start them in the Tasks panel and record each task ID/status here.
5. Download the CSV and GeoTIFF outputs and run the Python workflow using the real sensor CSV.

The site asset must contain `site_id`, `name`, `area_type`, `longitude`, and `latitude`; `is_reference` is optional. The script maps longitude/latitude into point geometry so a CSV table asset works even if Earth Engine did not create geometry automatically.

Before downloading, check the printed scene count, inspect the QA_PIXEL cloud/shadow mask and NDWI > 0.3 water screening, and confirm every Drive task reached COMPLETED in the Tasks panel. Copy task IDs and statuses into the project record below. Export calls only create Earth Engine tasks; they do not start automatically.

## Project record

- GEE project ID: pending
- Boundary asset ID: pending
- Site asset ID: pending
- Code Editor script URL: pending
- Export task IDs: pending
- Date interval and scene IDs: pending
- Water-mask review/source: pending
