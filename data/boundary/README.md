# Supplied BBMP boundary

`BBMP.geojson` is the boundary file supplied by the user. Its described source is the [DataMeet Bangalore municipal data folder](https://github.com/datameet/Municipal_Spatial_Data/tree/master/Bangalore), which identifies the 2022 BBMP ward delimitation as scraped from KSRSAC and states a [CC BY-SA 2.5 India license](https://creativecommons.org/licenses/by-sa/2.5/in/). Retain that attribution and license when redistributing this file or a derivative.

## Preflight

- 243 `Polygon` features; CRS `EPSG:4326`.
- Bounds: 77.4598797–77.7843613° E, 12.8334905–13.1426195° N.
- Six geometries are invalid: wards 1, 34, 105 have a hole outside the shell; wards 128 and 129 have a self-intersection at the same coordinate; ward 206 has a hole outside the shell.
- A diagnostic Shapely `make_valid` pass yields valid polygonal/multipolygon geometries but changes summed area after projection to EPSG:32643 by about 1.85%. No repaired derivative is supplied because that difference needs review.

This is a candidate BBMP boundary, not confirmed project AOI. Preserve this original input. Resolve the invalid wards against the source and confirm the intended analysis boundary before uploading to GEE. It contains boundary geometry only; it contains no sensor observations and is never used as training data.
