#!/usr/bin/env python3
"""Bundle generated city-scale rasters, example sites, and ward stats for JavaFX."""
from __future__ import annotations

import argparse
import json
import shutil
from pathlib import Path

import pandas as pd
import rasterio
from rasterio.warp import transform_bounds


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--outputs", type=Path, default=Path("outputs/real"))
    parser.add_argument("--sites", type=Path, default=Path("data/real/bengaluru_site_validation_samples.csv"))
    parser.add_argument("--out", type=Path, default=Path("src/main/resources/map"))
    args = parser.parse_args()
    required = [args.outputs / "prediction.png", args.outputs / "bengaluru_lst_c.png",
                args.outputs / "bengaluru_ward_lst_stats.geojson", args.outputs / "training_predictors_100m.tif", args.sites]
    missing = [str(path) for path in required if not path.is_file() or path.stat().st_size == 0]
    if missing:
        parser.error("missing or empty inputs: " + ", ".join(missing))

    args.out.mkdir(parents=True, exist_ok=True)
    prediction_asset = args.out / "city-scale-prediction.png"
    satellite_asset = args.out / "city-scale-satellite-lst.png"
    shutil.copyfile(args.outputs / "prediction.png", prediction_asset)
    shutil.copyfile(args.outputs / "bengaluru_lst_c.png", satellite_asset)
    with rasterio.open(args.outputs / "training_predictors_100m.tif") as dataset:
        west, south, east, north = transform_bounds(dataset.crs, "EPSG:4326", *dataset.bounds)
    sites = pd.read_csv(args.sites, dtype={"site_id": str})
    site_records = []
    for row in sites.to_dict("records"):
        site_records.append({
            "site_id": str(row["site_id"]),
            "name": str(row.get("name") or row["site_id"]),
            "area_type": str(row.get("area_type") or "Unknown"),
            "latitude": float(row["latitude"]),
            "longitude": float(row["longitude"]),
            "is_example": str(row.get("is_example", "true")).lower() == "true",
        })
    wards = json.loads((args.outputs / "bengaluru_ward_lst_stats.geojson").read_text(encoding="utf-8"))
    config = {
        "bounds": [[south, west], [north, east]],
        "predictionUrl": prediction_asset.name,
        "satelliteUrl": satellite_asset.name,
        "sites": site_records,
        "wards": wards,
        "sceneId": wards.get("metadata", {}).get("scene_id"),
        "date": wards.get("metadata", {}).get("date"),
    }
    config_js = "window.CITY_SCALE_CONFIG = " + json.dumps(config, ensure_ascii=False, separators=(",", ":")) + ";\n"
    (args.out / "city-scale-config.js").write_text(config_js, encoding="utf-8")
    print(json.dumps({
        "config": str(args.out / "city-scale-config.js"),
        "prediction_png_bytes": prediction_asset.stat().st_size,
        "satellite_png_bytes": satellite_asset.stat().st_size,
        "site_count": len(site_records),
        "all_sites_are_examples": all(site["is_example"] for site in site_records),
        "ward_count": len(wards.get("features", [])),
        "bounds_wgs84": config["bounds"],
        "scene_id": config["sceneId"],
    }, indent=2))


if __name__ == "__main__":
    main()
