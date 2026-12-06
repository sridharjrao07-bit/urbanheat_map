#!/usr/bin/env python3
"""Create explicitly synthetic inputs for an end-to-end pipeline smoke run.

These are simulated values and coordinates, not Bengaluru observations or
validation. Nothing is sourced from seed.sql.
"""
from pathlib import Path

import numpy as np
import pandas as pd
import rasterio
import geopandas as gpd
from pyproj import Transformer
from rasterio.features import rasterize
from rasterio.transform import from_origin
from shapely import make_valid
from shapely.ops import unary_union

SEED = 20261202
FEATURES = ["NDVI", "NDBI", "NDWI", "albedo", "built_intensity",
            "SR_B2", "SR_B3", "SR_B4", "SR_B5", "SR_B6", "SR_B7"]


def main(out=Path("data/synthetic"), boundary_path=Path("data/boundary/BBMP.geojson")):
    if not boundary_path.is_file():
        raise SystemExit(f"Required boundary file is missing: {boundary_path}")
    rng = np.random.default_rng(SEED)
    out.mkdir(parents=True, exist_ok=True)
    # Repair only in memory to make a synthetic smoke-test mask rasterizable.
    # Preserve the supplied source and report the area change in the notice.
    boundary = gpd.read_file(boundary_path).to_crs("EPSG:32643")
    source_area = float(boundary.geometry.area.sum())
    repaired = [make_valid(geom) for geom in boundary.geometry]
    boundary_union = unary_union(repaired)
    repaired_area = float(sum(geom.area for geom in repaired))
    min_x, min_y, max_x, max_y = boundary_union.bounds
    left = np.floor(min_x / 1000) * 1000
    top = np.ceil(max_y / 1000) * 1000
    width = int(np.ceil((max_x - left) / 1000))
    height = int(np.ceil((top - min_y) / 1000))
    transform = from_origin(left, top, 1000, 1000)
    inside = rasterize([(boundary_union, 1)], out_shape=(height, width),
                       transform=transform, fill=0, all_touched=False,
                       dtype="uint8").astype(bool)
    rows, cols = np.indices((height, width))
    x = left + cols * 1000 + 500
    y = top - rows * 1000 - 500
    ndvi = np.clip(.12 + .50 * rows / 19 + .08 * np.sin(cols / 3) + rng.normal(0, .04, rows.shape), -1, 1)
    ndbi = np.clip(.42 - .62 * ndvi + .08 * cols / 24 + rng.normal(0, .05, rows.shape), -1, 1)
    ndwi = np.clip(-.12 + .15 * np.cos(rows / 3) + rng.normal(0, .07, rows.shape), -1, 1)
    # Add two explicitly synthetic water patches; they are excluded from RF fit.
    water = (((rows - height * .25) ** 2 + (cols - width * .3) ** 2 < 5) |
             ((rows - height * .7) ** 2 + (cols - width * .72) ** 2 < 6)) & inside
    ndwi[water] = .55; ndvi[water] = .04; ndbi[water] = -.25
    albedo = np.clip(.24 + .12 * ndbi - .05 * ndvi + rng.normal(0, .025, rows.shape), .05, .8)
    red = np.clip(.22 - .12 * ndvi + rng.normal(0, .015, rows.shape), .02, .5)
    nir = red * (1 + ndvi) / np.maximum(1 - ndvi, .05)
    blue = np.clip(red * .85 + rng.normal(0, .01, rows.shape), .01, .4)
    green = nir * (1 + ndwi) / np.maximum(1 - ndwi, .05)
    swir1 = nir * (1 + ndbi) / np.maximum(1 - ndbi, .05)
    swir2 = np.clip(swir1 * .82 + rng.normal(0, .02, rows.shape), .01, .8)
    built = ndbi - ndvi
    lst = (37.0 - 7.0 * ndvi + 4.2 * ndbi - 1.3 * ndwi + 2.0 * albedo
           + .7 * np.sin(cols / 4) + rng.normal(0, .45, rows.shape))
    lst[water] = 25.5 + rng.normal(0, .25, int(water.sum()))
    raster_values = {"NDVI": ndvi, "NDBI": ndbi, "NDWI": ndwi, "albedo": albedo,
        "built_intensity": built, "SR_B2": blue, "SR_B3": green, "SR_B4": red,
        "SR_B5": nir, "SR_B6": swir1, "SR_B7": swir2}
    for value in raster_values.values(): value[~inside] = np.nan
    lst[~inside] = np.nan
    eligible = np.flatnonzero(inside.ravel() & ~water.ravel())
    if len(eligible) < 500:
        raise SystemExit(f"Boundary contains only {len(eligible)} eligible synthetic pixels; at least 500 are required")
    sampled = rng.choice(eligible, size=500, replace=False)
    pixels = pd.DataFrame({name: value.ravel()[sampled] for name, value in raster_values.items()})
    pixels["LST_C"] = lst.ravel()[sampled]
    pixels["x_m"] = x.ravel()[sampled]; pixels["y_m"] = y.ravel()[sampled]
    pixels["sample_data_type"] = "synthetic_smoke_test"
    pixels.to_csv(out / "bengaluru_pixel_training_samples.csv", index=False)

    profile = {"driver": "GTiff", "height": height, "width": width,
        "count": len(FEATURES), "dtype": "float32", "crs": "EPSG:32643",
        "transform": transform, "compress": "deflate", "nodata": float("nan")}
    with rasterio.open(out / "bengaluru_predictors_30m.tif", "w", **profile) as dst:
        for i, feature in enumerate(FEATURES, 1):
            dst.write(raster_values[feature].astype("float32"), i); dst.set_band_description(i, feature)
    profile["count"] = 1
    with rasterio.open(out / "bengaluru_lst_c.tif", "w", **profile) as dst:
        dst.write(lst.astype("float32"), 1); dst.set_band_description(1, "LST_C")

    sites = []
    to_wgs84 = Transformer.from_crs("EPSG:32643", "EPSG:4326", always_xy=True)
    site_indices = rng.choice(eligible, size=10, replace=False)
    site_rc = [np.unravel_index(int(ix), inside.shape) for ix in site_indices]
    site_xy = [(float(x[r, c]), float(y[r, c])) for r, c in site_rc]
    sensor_rows = []
    city_mean = float(np.nanmean(lst[inside]))
    for i, (sx, sy) in enumerate(site_xy, 1):
        col = int(np.clip(round((sx - left - 500) / 1000), 0, width - 1))
        row = int(np.clip(round((top - 500 - sy) / 1000), 0, height - 1))
        lon, lat = to_wgs84.transform(sx, sy)
        props = {key: float(value[row, col]) for key, value in raster_values.items()}
        site_lst = float(lst[row, col] + rng.normal(0, .1))
        sites.append({"site_id": f"SYN{i:02d}", "name": f"Synthetic site {i}",
            "area_type": ["Residential", "Commercial", "Industrial", "Green/Reference"][i % 4],
            "is_reference": i % 4 == 3, "longitude": lon, "latitude": lat,
            "LST_C": site_lst, **props, "sample_data_type": "synthetic_smoke_test"})
        synthetic_uhi = .45 * (site_lst - city_mean) + rng.normal(0, .6)
        sensor_rows.append({"site_id": f"SYN{i:02d}", "timestamp_iso8601": "2024-01-01T10:15:00+05:30",
            "sensor_type": "simulated sensor; smoke-test only", "measurement_type": "air_temperature",
            "measured_uhi_c": synthetic_uhi, "measured_lst_c": "",
            "reference_definition": "synthetic city-mean anomaly", "notes": "SYNTHETIC ONLY; not a field observation",
            "is_example": False, "sample_data_type": "synthetic_smoke_test"})
    pd.DataFrame(sites).to_csv(out / "bengaluru_site_validation_samples.csv", index=False)
    pd.DataFrame(sensor_rows).to_csv(out / "sensor_measurements.csv", index=False)
    area_change = (repaired_area / source_area - 1) * 100 if source_area else float("nan")
    (out / "DATASET_NOTICE.txt").write_text(
        "SYNTHETIC SMOKE-TEST DATA ONLY. Coordinates, rasters, site values, and sensor values are simulated; "
        "no seed.sql observations used. The provided candidate BBMP ward boundary was used only as an AOI mask. "
        f"Invalid ward geometries were repaired in memory with Shapely make_valid for rasterization; summed ward area changed by {area_change:.2f}%. "
        "This does not validate the boundary or make temperature values real.\n", encoding="utf-8")
    print(f"Wrote synthetic smoke inputs: {len(pixels)} pixel rows, {len(sites)} held-out sites; seed={SEED}")


if __name__ == "__main__":
    main()
