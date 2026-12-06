# Acquisition provenance

User-supplied console output identifies Planetary Computer scene `LC09_L2SP_144051_20240505_02_T1`, acquired 2024-05-05 at 05:10:28.588625Z, with reported cloud cover 0.02%. The four archive file sizes match the pasted acquisition log exactly. The run reported 784,066 valid pixels and sampled 8,000 with seed 20261202.

The acquisition log included a RuntimeWarning converting NaN QA_PIXEL values to uint16. `analysis/acquire_landsat_planetary.py` was updated to keep non-finite QA pixels invalid before conversion. The supplied rasters were not regenerated after that code correction, so the possible effect of the warning on the saved mask was not independently quantified. Site rows are illustrative coordinates (`is_example=true`), not field observations.
