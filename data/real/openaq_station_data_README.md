# OpenAQ Bengaluru station temperatures

`openaq_station_readings.csv` contains actual OpenAQ temperature-sensor observations fetched on 2026-12-07 from 2026-12-05 00:00 through 2026-12-07 23:59:59 Asia/Kolkata. It has 480 records from three currently reporting stations:

- Hebbal reference proxy (`OA6984`): 159 readings.
- Silk Board (`OA6975`): 164 readings.
- Jayanagar 5th Block (`OA6973`): 157 readings.

Sanegurava Halli (`OA5644`), Kasturi Nagar (`OA3409388`), and Peenya (`OA5607`) had no temperature readings in that interval. Do not fill their missing rows with estimates. Of the 480 readings, 321 urban readings have a Hebbal reading within the app's 30-minute matching tolerance.

The observations are 15-minute temperature intervals. The importer timestamp is the midpoint of each reported interval. The app-import file has exactly `location_code,recorded_at,temperature_c,source` columns and uses `CSV` as the source label. `openaq_station_provenance.csv` maps every value to its OpenAQ location and sensor IDs; `openaq_station_locations.csv` records station names, coordinates, provider, role, and source link.

These are near-surface air-temperature station measurements, not Landsat surface temperature. The available readings are from December 2026 and do not coincide with the 2024-05-05 Landsat scene; do not use them for satellite-versus-ground validation against that scene. Hebbal is a vegetated institutional reference proxy, not an interior park reference. Label any contrast as station-based air-temperature UHI context with that limitation.

OpenAQ requires attribution to OpenAQ and the underlying data provider. The station pages identify CPCB/KSPCB as provider/owner; see the links in `openaq_station_locations.csv` and the [OpenAQ data terms](https://docs.openaq.org/about/terms). The API key is read from `OPENAQ_API_KEY` in the process environment or ignored project-root `.env`; it is not stored in these outputs.

## Fetching

Set `OPENAQ_API_KEY` locally, then run:

```powershell
python analysis/acquire_openaq_stations.py --from "2026-12-05T00:00:00+05:30" --to "2026-12-07T23:59:59+05:30"
```

The default is the latest 72 hours. Before importing readings into the Java application, create active location records whose codes match the `OA...` codes in the readings CSV. Use the station metadata CSV for coordinates and confirm each location's area type and environmental attributes in the app. The six OpenAQ stations are not all currently reporting temperature, so only the three listed above can populate readings from this fetch.
