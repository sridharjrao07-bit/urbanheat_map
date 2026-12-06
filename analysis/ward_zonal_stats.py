#!/usr/bin/env python3
"""Summarize single-scene satellite and RF LST by supplied BBMP ward geometry."""
from __future__ import annotations

import argparse
import json
from pathlib import Path

import geopandas as gpd
import numpy as np
import rasterio
from rasterio.mask import mask


def zonal_mean(dataset: rasterio.io.DatasetReader, geometry) -> tuple[float | None, int]:
    masked, _ = mask(dataset, [geometry], crop=True, filled=False)
    values = np.ma.asarray(masked[0], dtype="float64")
    valid = ~np.ma.getmaskarray(values) & np.isfinite(values.data)
    if dataset.nodata is not None:
        valid &= values.data != dataset.nodata
    count = int(valid.sum())
    return (float(values.data[valid].mean()) if count else None), count


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--wards", type=Path, default=Path("data/boundary/bengaluru_wards_repaired.geojson"))
    parser.add_argument("--observed", type=Path, default=Path("outputs/real/training_lst_100m.tif"))
    parser.add_argument("--predicted", type=Path, default=Path("outputs/real/prediction.tif"))
    parser.add_argument("--metrics", type=Path, default=Path("outputs/real/metrics.json"))
    parser.add_argument("--out", type=Path, default=Path("outputs/real/bengaluru_ward_lst_stats.geojson"))
    args = parser.parse_args()
    required = [args.wards, args.observed, args.predicted, args.metrics]
    missing = [str(path) for path in required if not path.is_file() or path.stat().st_size == 0]
    if missing:
        parser.error("missing or empty inputs: " + ", ".join(missing))

    wards = gpd.read_file(args.wards)
    if wards.crs is None or not wards.geometry.is_valid.all():
        raise ValueError("Ward GeoJSON must have a CRS and valid repaired geometries")
    with rasterio.open(args.observed) as observed, rasterio.open(args.predicted) as predicted:
        if observed.crs != predicted.crs or observed.transform != predicted.transform:
            raise ValueError("Observed and predicted rasters must be on the same grid")
        wards = wards.to_crs(observed.crs)
        observed_values = []
        predicted_values = []
        observed_counts = []
        predicted_counts = []
        for geometry in wards.geometry:
            observed_mean, observed_count = zonal_mean(observed, geometry)
            predicted_mean, predicted_count = zonal_mean(predicted, geometry)
            observed_values.append(observed_mean)
            predicted_values.append(predicted_mean)
            observed_counts.append(observed_count)
            predicted_counts.append(predicted_count)
    wards["satellite_mean_lst_c"] = observed_values
    wards["modeled_mean_lst_c"] = predicted_values
    wards["satellite_pixel_count"] = observed_counts
    wards["modeled_pixel_count"] = predicted_counts
    wards = wards.to_crs("EPSG:4326")
    collection = json.loads(wards.to_json(drop_id=True))
    metrics = json.loads(args.metrics.read_text(encoding="utf-8"))
    collection["metadata"] = {
        "scene_id": (metrics.get("acquisition") or {}).get("scene_id", "unverified scene"),
        "date": (metrics.get("acquisition") or {}).get("date"),
        "support_m": metrics.get("training_support_m"),
        "disclaimer": "Single-scene ward summaries are spatial context, not field measurements; modeled LST is model output, not ground truth.",
    }
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(json.dumps(collection, ensure_ascii=False), encoding="utf-8")
    print(json.dumps({
        "output": str(args.out),
        "ward_count": len(wards),
        "valid_satellite_wards": sum(value is not None for value in observed_values),
        "valid_modeled_wards": sum(value is not None for value in predicted_values),
        "scene_id": collection["metadata"]["scene_id"],
        "support_m": collection["metadata"]["support_m"],
        "disclaimer": collection["metadata"]["disclaimer"],
    }, indent=2))


if __name__ == "__main__":
    main()
