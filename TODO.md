# Urbanheat Map — Current TODO

## Completed

- Prepared `data/boundary/bengaluru_city_dissolved.geojson` from the supplied BBMP boundary; original source preserved.
- Acquired the 2024-05-05 Landsat 9 scene through Planetary Computer (scene `LC09_L2SP_144051_20240505_02_T1`; cloud cover 0.02%) and stored the four scene-derived inputs in `data/real/`.
- Ran the pixel-level RF, NDVI-only, and city-mean comparisons using 5 km spatial blocks and seed `20261202`; results are in `outputs/real/metrics.json`.
- Recorded that field validation was skipped because the sensor CSV contains examples only.
- Updated the baseline comparison, README callout, status report, offline demo, and 90-second demo script.
- Verified the demo in a local browser; screenshot artifacts and Network panel capture are in `docs/screenshots/`.
- Corrected the Liang OLI albedo formula in the GEE and local acquisition code.

## Remaining

- Record the 90-second demo using `docs/video_script_90s.md` and add the recording path/duration when available.
- Conduct the field campaign and replace example sensor rows with real, time-matched measurements and a documented UHI reference before pilot validation.

## Documented QA caveat

The supplied acquisition log reported an invalid-value cast warning for NaN QA_PIXEL values. The acquisition script now treats non-finite QA values as invalid before casting. The archived scene rasters were not regenerated; the warning and this limitation are documented in `data/real/PROVENANCE_NOTE.md` and `docs/CITY_SCALE_METHODOLOGY_STATUS.md`.
