# Sensor measurements CSV

Replace every `EXAMPLE-*` row with a real site measurement before analysis. The examples have `is_example=true` and blank values. The pipeline skips pilot validation and logs this fact when no real measurements are supplied; it never converts examples into observations.

Columns:

- `site_id`: exact ID shared with the GEE site validation table.
- `timestamp_iso8601`: timestamp with timezone, preferably ISO-8601 such as `2025-04-12T10:20:00+05:30`.
- `sensor_type`: instrument/model and measured quantity.
- `measurement_type`: `air_temperature`, `surface_temperature`, or `uhi_c`.
- `measured_uhi_c`: independently calculated ground UHI using the documented reference definition.
- `measured_lst_c`: nullable; populate only if the instrument actually measured comparable surface temperature.
- `reference_definition`: sensor baseline and reference site/window used to derive UHI.
- `notes`: quality flags, calibration, and timing context.
- `is_example`: `true` for examples; real rows must set `false`.

Never copy rows from `seed.sql`: those readings and locations are illustrative only. Air-temperature UHI may be correlated with satellite LST anomalies, but it is not commensurate for RMSE against LST.
