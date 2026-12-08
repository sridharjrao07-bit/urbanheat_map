#!/usr/bin/env python3
"""Create local Bengaluru Landsat C2 L2 training rasters from one scene.

This processor does not apply NDVI emissivity: ST_B10 is already an L2
surface-temperature product. It never reads illustrative seed.sql values.
"""
from __future__ import annotations

import argparse
import json
from pathlib import Path

import geopandas as gpd
import numpy as np
import pandas as pd
import rasterio
from rasterio.mask import mask
from rasterio.warp import transform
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
FEATURES = ["NDVI", "NDBI", "NDWI", "albedo", "built_intensity",
            "SR_B2", "SR_B3", "SR_B4", "SR_B5", "SR_B6", "SR_B7"]


def one_file(folder: Path, pattern: str) -> Path:
    matches = sorted(folder.glob(pattern))
    if len(matches) != 1:
        raise FileNotFoundError(f"Expected exactly one {pattern}; found {len(matches)}")
    return matches[0]


def clipped(path: Path, geom, boundary_crs, *, categorical=False):
    with rasterio.open(path) as src:
        if src.crs is None:
            raise ValueError(f"Raster has no CRS: {path}")
        geom_in_raster = project_boundary_geometry(geom, boundary_crs, src.crs)
        data, transform_out = mask(src, [mapping(geom_in_raster)], crop=True,
                                   filled=False, all_touched=False)
        values = data[0]
        return values, transform_out, src.profile.copy(), src.crs


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--scene-dir", type=Path, required=True)
    ap.add_argument("--boundary", type=Path, default=Path("data/boundary/bengaluru_city_dissolved.geojson"))
    ap.add_argument("--sites", type=Path, default=None, help="Optional real sites CSV: site_id,name,area_type,longitude,latitude")
    ap.add_argument("--out", type=Path, default=Path("data/real"))
    ap.add_argument("--samples", type=int, default=7500)
    args = ap.parse_args()
    if not args.scene_dir.is_dir(): ap.error(f"scene directory not found: {args.scene_dir}")
    if not args.boundary.is_file(): ap.error(f"dissolved boundary not found: {args.boundary}")
    if args.sites and not args.sites.is_file(): ap.error(f"sites file not found: {args.sites}")
    if not 5000 <= args.samples <= 10000: ap.error("--samples must be between 5000 and 10000")
    boundary = gpd.read_file(args.boundary)
    if len(boundary) != 1 or not boundary.geometry.iloc[0].is_valid:
        raise ValueError("Boundary must contain exactly one valid dissolved city geometry")
    if boundary.crs is None:
        raise ValueError("Boundary file must declare a CRS")
    boundary_crs = boundary.crs
    geom = boundary.geometry.iloc[0]

    st_file = one_file(args.scene_dir, "*_ST_B10.TIF")
    qa_file = one_file(args.scene_dir, "*_QA_PIXEL.TIF")
    stqa_file = one_file(args.scene_dir, "*_ST_QA.TIF")
    # Clip every band to the same AOI. QA_PIXEL uses the ST grid (30 m).
    st_masked, out_transform, profile, crs = clipped(st_file, geom, boundary_crs)
    qa, qa_transform, _, _ = clipped(qa_file, geom, boundary_crs)
    stqa, stqa_transform, _, _ = clipped(stqa_file, geom, boundary_crs)
    if any(t != out_transform for t in (qa_transform, stqa_transform)):
        raise ValueError("ST_B10, QA_PIXEL and ST_QA must align on the same grid")
    st_dn = st_masked.astype("float32").filled(np.nan)
    qa_mask = qa_pixel_invalid_mask(np.ma.filled(qa, 0)) | np.ma.getmaskarray(qa)
    valid = np.isfinite(st_dn) & ~np.ma.getmaskarray(st_masked) & ~qa_mask
    lst_c = scale_landsat_lst_c(st_dn)
    # ST_QA is retained as a temperature uncertainty layer in Kelvin.
    uncertainty_k = scale_st_qa_k(stqa.astype("float32").filled(np.nan))

    reflectance = {}
    for band in range(2, 8):
        path = one_file(args.scene_dir, f"*_SR_B{band}.TIF")
        raw, band_transform, _, _ = clipped(path, geom, boundary_crs)
        if band_transform != out_transform:
            raise ValueError(f"SR_B{band} does not align to ST_B10 grid")
        reflectance[band] = scale_surface_reflectance(raw.astype("float32").filled(np.nan))
        valid &= np.isfinite(reflectance[band]) & ~np.ma.getmaskarray(raw)
    b2, b3, b4, b5, b6, b7 = (reflectance[i] for i in range(2, 8))

    indices = calculate_indices(red=b4, green=b3, nir=b5, swir1=b6)
    ndvi, ndbi, ndwi = indices["NDVI"], indices["NDBI"], indices["NDWI"]
    albedo = liang_albedo(blue=b2, red=b4, nir=b5, swir1=b6, swir2=b7)
    built = calculate_built_intensity(ndbi, ndvi)
    layers = [ndvi, ndbi, ndwi, albedo, built, b2, b3, b4, b5, b6, b7]
    predictors = np.stack(layers).astype("float32")
    valid &= np.all(np.isfinite(predictors), axis=0)
    args.out.mkdir(parents=True, exist_ok=True)
    out_profile = profile.copy()
    out_profile.update(driver="GTiff", crs=crs, transform=out_transform,
                       height=lst_c.shape[0], width=lst_c.shape[1], count=len(FEATURES),
                       dtype="float32", nodata=-9999, compress="deflate")
    with rasterio.open(args.out / "bengaluru_predictors_30m.tif", "w", **out_profile) as dst:
        for i, (name, layer) in enumerate(zip(FEATURES, predictors), 1):
            dst.write(np.where(valid, layer, -9999).astype("float32"), i)
            dst.set_band_description(i, name)
        dst.update_tags(source="USGS Landsat Collection 2 Level-2", seed=SEED,
                        lst_note="ST_B10 scale only; no NDVI emissivity correction")
    lst_profile = out_profile.copy(); lst_profile.update(count=1)
    with rasterio.open(args.out / "bengaluru_lst_c.tif", "w", **lst_profile) as dst:
        dst.write(np.where(valid, lst_c, -9999).astype("float32"), 1)
        dst.set_band_description(1, "LST_C")
        dst.update_tags(lst_scale="DN * 0.00341802 + 149.0 - 273.15", emissivity="No additional correction")
    qa_profile = lst_profile.copy()
    with rasterio.open(args.out / "st_uncertainty_k.tif", "w", **qa_profile) as dst:
        dst.write(np.where(valid, uncertainty_k, -9999).astype("float32"), 1)
        dst.set_band_description(1, "ST_QA_uncertainty_K")

    rows, cols = np.where(valid)
    if len(rows) < args.samples:
        raise ValueError(f"Only {len(rows)} valid pixels inside the boundary; cannot sample {args.samples}")
    rng = np.random.default_rng(SEED)
    chosen = rng.choice(len(rows), args.samples, replace=False)
    rr, cc = rows[chosen], cols[chosen]
    xs = out_transform.c + (cc + .5) * out_transform.a + (rr + .5) * out_transform.b
    ys = out_transform.f + (cc + .5) * out_transform.d + (rr + .5) * out_transform.e
    if crs.to_epsg() != 32643:
        xs, ys = transform(crs, "EPSG:32643", xs.tolist(), ys.tolist())
    table = {name: predictors[i, rr, cc] for i, name in enumerate(FEATURES)}
    table.update(LST_C=lst_c[rr, cc], x_m=xs, y_m=ys,
                 sample_data_type="real_landsat_local")
    pd.DataFrame(table).to_csv(args.out / "bengaluru_pixel_training_samples.csv", index=False)

    if args.sites:
        sites = pd.read_csv(args.sites, dtype={"site_id": str})
        required = {"site_id", "longitude", "latitude"}
        if not required.issubset(sites.columns): raise ValueError(f"Sites CSV must include {sorted(required)}")
        is_example = False
    else:
        # Coordinates only, sourced from illustrative seed locations; no seed temperatures are read.
        sites = pd.DataFrame([
            ("EXAMPLE-01", "Site 1", "example", 77.5946, 12.9716),
            ("EXAMPLE-02", "Site 2", "example", 77.5800, 12.9352),
            ("EXAMPLE-03", "Site 3", "example", 77.6100, 12.9800),
            ("EXAMPLE-04", "Site 4", "example", 77.5500, 12.9900),
            ("EXAMPLE-05", "Site 5", "example", 77.6300, 12.9400),
            ("EXAMPLE-06", "Site 6", "example", 77.5700, 13.0200),
            ("EXAMPLE-07", "Site 7", "example", 77.6500, 12.9700),
            ("EXAMPLE-08", "Site 8", "example", 77.5200, 12.9200),
            ("EXAMPLE-09", "Site 9", "example", 77.6000, 13.0400),
            ("EXAMPLE-10", "Site 10", "example", 77.6800, 12.9100),
        ], columns=["site_id", "name", "area_type", "longitude", "latitude"])
        is_example = True
        print("Seed sites used for pipeline test only — not real field data.")
    sx, sy = transform("EPSG:4326", crs, sites.longitude.tolist(), sites.latitude.tolist())
    site_rows = []
    inv = ~out_transform
    for i, (x, y) in enumerate(zip(sx, sy)):
        col, row = inv * (x, y); row, col = int(np.floor(row)), int(np.floor(col))
        rec = sites.iloc[i].to_dict()
        rec.update({name: float(predictors[k, row, col]) if 0 <= row < valid.shape[0] and 0 <= col < valid.shape[1] and valid[row,col] else np.nan
                    for k, name in enumerate(FEATURES)})
        rec["LST_C"] = float(lst_c[row, col]) if 0 <= row < valid.shape[0] and 0 <= col < valid.shape[1] and valid[row,col] else np.nan
        rec["is_example"] = is_example
        site_rows.append(rec)
    pd.DataFrame(site_rows).to_csv(args.out / "bengaluru_site_validation_samples.csv", index=False)
    print(json.dumps({"scene_directory": str(args.scene_dir), "valid_pixels": int(valid.sum()),
        "sampled_pixels": args.samples, "sample_seed": SEED, "cloud_masked_pixels": int(qa_mask.sum()),
        "outputs": {p.name: p.stat().st_size for p in args.out.glob("bengaluru_*")}}, indent=2))


if __name__ == "__main__":
    main()
