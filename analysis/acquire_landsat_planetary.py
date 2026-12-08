#!/usr/bin/env python3
"""Acquire and process a Landsat C2 L2 scene from Microsoft Planetary Computer."""
from __future__ import annotations

import argparse
from datetime import datetime
from pathlib import Path

import geopandas as gpd
import numpy as np
import pandas as pd
import planetary_computer
import rasterio
from pystac_client import Client
from rasterio.mask import mask
from rasterio.warp import transform as warp_transform
from rasterio.vrt import WarpedVRT
from shapely.geometry import mapping

try:
    from .landsat_common import (
        calculate_built_intensity,
        calculate_indices,
        liang_albedo,
        qa_pixel_invalid_mask,
        project_boundary_geometry,
        scale_landsat_lst_c,
        scale_st_qa_k,
        scale_surface_reflectance,
    )
except ImportError:
    from landsat_common import (
        calculate_built_intensity,
        calculate_indices,
        liang_albedo,
        qa_pixel_invalid_mask,
        project_boundary_geometry,
        scale_landsat_lst_c,
        scale_st_qa_k,
        scale_surface_reflectance,
    )

SEED = 20261202
STAC = "https://planetarycomputer.microsoft.com/api/stac/v1"
COLLECTION = "landsat-c2-l2"
BBOX = [77.45, 12.80, 77.75, 13.15]
DATE_RANGE = "2024-03-01/2024-05-31"
ASSET_MAP = {
    "SR_B2": "blue", "SR_B3": "green", "SR_B4": "red", "SR_B5": "nir08",
    "SR_B6": "swir16", "SR_B7": "swir22", "ST_B10": "lwir11",
    "ST_QA": "qa", "QA_PIXEL": "qa_pixel",
}
REFLECTANCE_BANDS = ["SR_B2", "SR_B3", "SR_B4", "SR_B5", "SR_B6", "SR_B7"]
ASSETS = list(ASSET_MAP)
SITES = [
    ("LOC001", "Cubbon Park", "Green/Reference", True, 77.5929, 12.9763),
    ("LOC002", "Lalbagh", "Green/Reference", True, 77.5848, 12.9507),
    ("LOC003", "Majestic", "Commercial", False, 77.5713, 12.9767),
    ("LOC004", "Commercial Street", "Commercial", False, 77.6090, 12.9831),
    ("LOC005", "Whitefield", "IT Corridor", False, 77.7500, 12.9698),
    ("LOC006", "Electronic City", "IT Corridor", False, 77.6602, 12.8452),
    ("LOC007", "Jayanagar", "Residential", False, 77.5838, 12.9250),
    ("LOC008", "Koramangala", "Residential", False, 77.6245, 12.9352),
    ("LOC009", "Peenya Industrial Area", "Industrial", False, 77.5273, 13.0329),
    ("LOC010", "Hebbal", "Residential", False, 77.5970, 13.0358),
]


def search_items():
    catalog = Client.open(STAC)
    search = catalog.search(collections=[COLLECTION], bbox=BBOX, datetime=DATE_RANGE,
                            query={"eo:cloud_cover": {"lt": 10}})
    return sorted(list(search.items()), key=lambda item: float(item.properties.get("eo:cloud_cover", 100)))


def show_candidates(items):
    print("STAC candidates (ID | date | cloud % | WRS path/row)")
    for item in items:
        p = item.properties
        print(f"{item.id} | {p.get('datetime','')} | {p.get('eo:cloud_cover','?')} | "
              f"{p.get('landsat:wrs_path',p.get('landsat:wrspath','?'))}/"
              f"{p.get('landsat:wrs_row',p.get('landsat:wrsrow','?'))}")


def read_clip(item, asset_key, geom, boundary_crs):
    # Sign at load time: refresh this asset URL immediately before rasterio.open.
    signed = planetary_computer.sign(item)
    asset = signed.assets[asset_key]
    with rasterio.open(asset.href) as src:
        if src.crs is None:
            raise ValueError(f"Asset has no CRS: {asset.href}")
        projected = project_boundary_geometry(geom, boundary_crs, src.crs)
        # Convert integer source bands to float before filling masked cells with NaN.
        with WarpedVRT(src, crs=src.crs, transform=src.transform,
                       width=src.width, height=src.height, dtype="float32", nodata=np.nan) as vrt:
            data, out_transform = mask(vrt, [mapping(projected)], crop=True,
                                       filled=True, nodata=np.nan)
            return data[0].astype("float32"), out_transform, vrt.profile.copy(), src.crs


def acquire(item, boundary_path: Path, out: Path):
    # Sign the full item afresh immediately before loading assets.
    signed = planetary_computer.sign(item)
    boundary = gpd.read_file(boundary_path)
    if len(boundary) != 1 or not boundary.geometry.iloc[0].is_valid:
        raise ValueError("Expected exactly one valid dissolved city polygon")
    if boundary.crs is None:
        raise ValueError("Boundary file must declare a CRS")
    boundary_crs = boundary.crs
    geom = boundary.geometry.iloc[0]
    bands, common_transform, profile, scene_crs = {}, None, None, None
    for key, asset_key in ASSET_MAP.items():
        if asset_key not in signed.assets:
            raise KeyError(f"Landsat item is missing required asset {asset_key!r}")
        arr, transform_out, this_profile, this_crs = read_clip(
            item, asset_key, geom, boundary_crs
        )
        if common_transform is None:
            common_transform, profile, scene_crs = transform_out, this_profile, this_crs
        elif arr.shape != bands[ASSETS[0]].shape or transform_out != common_transform or this_crs != scene_crs:
            raise ValueError(f"Asset grid mismatch for {key}; all requested bands must align")
        bands[key] = arr
        print(f"{asset_key}: shape={arr.shape}, CRS={this_crs}")

    sr = {name: scale_surface_reflectance(bands[name]) for name in REFLECTANCE_BANDS}
    b2, b3, b4, b5, b6, b7 = (sr[f"SR_B{i}"] for i in range(2, 8))
    indices = calculate_indices(red=b4, green=b3, nir=b5, swir1=b6)
    ndvi, ndbi, ndwi = indices["NDVI"], indices["NDBI"], indices["NDWI"]
    albedo = liang_albedo(blue=b2, red=b4, nir=b5, swir1=b6, swir2=b7)
    built = calculate_built_intensity(ndbi, ndvi)
    st_qa = scale_st_qa_k(bands["ST_QA"])
    lst_c = scale_landsat_lst_c(bands["ST_B10"])
    qa_raw = bands["QA_PIXEL"]
    qa_invalid = qa_pixel_invalid_mask(qa_raw)
    predictors = np.stack([ndvi, ndbi, ndwi, albedo, built, st_qa]).astype("float32")
    valid = ~qa_invalid & np.isfinite(lst_c) & np.all(np.isfinite(predictors), axis=0)
    lst_c = np.where(valid, lst_c, np.nan).astype("float32")
    predictors = np.where(valid[None, ...], predictors, np.nan).astype("float32")

    out.mkdir(parents=True, exist_ok=True)
    profile.update(driver="GTiff", crs=scene_crs, transform=common_transform,
                   height=lst_c.shape[0], width=lst_c.shape[1], count=6,
                   dtype="float32", nodata=np.nan, compress="deflate")
    stack_path = out / "bengaluru_predictors_30m.tif"
    with rasterio.open(stack_path, "w", **profile) as dst:
        for i, (name, arr) in enumerate(zip(["NDVI", "NDBI", "NDWI", "albedo", "built_intensity", "ST_QA"], predictors), 1):
            dst.write(arr, i); dst.set_band_description(i, name)
    lst_profile = profile.copy(); lst_profile.update(count=1)
    with rasterio.open(out / "bengaluru_lst_c.tif", "w", **lst_profile) as dst:
        dst.write(lst_c, 1); dst.set_band_description(1, "lst_c")

    rows, cols = np.where(valid)
    if len(rows) < 8000:
        raise ValueError(f"Only {len(rows)} clear valid pixels; 8,000 required")
    rng = np.random.default_rng(SEED)
    indices = rng.choice(len(rows), 8000, replace=False)
    rr, cc = rows[indices], cols[indices]
    sample = {"row": rr, "col": cc}
    for i, name in enumerate(["NDVI", "NDBI", "NDWI", "albedo", "built_intensity", "ST_QA"]):
        sample[name] = predictors[i, rr, cc]
    sample["lst_c"] = lst_c[rr, cc]
    pd.DataFrame(sample).to_csv(out / "bengaluru_pixel_training_samples.csv", index=False)

    sites = pd.DataFrame(SITES, columns=["site_id", "name", "area_type", "is_reference", "longitude", "latitude"])
    sites["is_example"] = True
    x, y = warp_transform("EPSG:4326", scene_crs, sites.longitude.tolist(), sites.latitude.tolist())
    inv = ~common_transform
    for i, name in enumerate(["NDVI", "NDBI", "NDWI", "albedo", "built_intensity", "ST_QA"]):
        vals = []
        for xx, yy in zip(x, y):
            col, row = inv * (xx, yy); row, col = int(np.floor(row)), int(np.floor(col))
            vals.append(float(predictors[i, row, col]) if 0 <= row < valid.shape[0] and 0 <= col < valid.shape[1] and valid[row, col] else np.nan)
        sites[name] = vals
    site_lst = []
    for xx, yy in zip(x, y):
        col, row = inv * (xx, yy); row, col = int(np.floor(row)), int(np.floor(col))
        site_lst.append(float(lst_c[row, col]) if 0 <= row < valid.shape[0] and 0 <= col < valid.shape[1] and valid[row, col] else np.nan)
    sites["lst_c"] = site_lst
    sites.to_csv(out / "bengaluru_site_validation_samples.csv", index=False)

    props = item.properties
    print(f"scene_id={item.id}")
    print(f"date={props.get('datetime')}")
    print(f"cloud_cover={props.get('eo:cloud_cover')}")
    print(f"valid_pixels={len(rows)}; sampled_pixels=8000; seed={SEED}")
    for p in sorted(out.glob("bengaluru_*")):
        print(f"{p.name}: {p.stat().st_size} bytes")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--search", action="store_true")
    ap.add_argument("--scene-id")
    ap.add_argument("--boundary", type=Path, default=Path("data/boundary/bengaluru_city_dissolved.geojson"))
    ap.add_argument("--out", type=Path, default=Path("data/real"))
    args = ap.parse_args()
    try:
        items = search_items()
    except Exception as exc:
        raise SystemExit(f"Planetary Computer STAC search failed at {STAC}: {type(exc).__name__}: {exc}")
    show_candidates(items)
    if args.search:
        print(f"candidate_count={len(items)}; collection={COLLECTION}; bbox={BBOX}; datetime={DATE_RANGE}; cloud<10")
        return
    if not items:
        raise SystemExit("No scenes matched; no date adjustment was made.")
    item = next((candidate for candidate in items if candidate.id == args.scene_id), None) if args.scene_id else items[0]
    if item is None:
        raise SystemExit(f"Requested scene ID not returned by search: {args.scene_id}")
    try:
        acquire(item, args.boundary, args.out)
    except Exception as exc:
        raise SystemExit(f"Planetary Computer acquisition failed for {item.id}: {type(exc).__name__}: {exc}")


if __name__ == "__main__":
    main()
