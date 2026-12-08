"""Predictor naming and native thermal-support aggregation utilities."""
from __future__ import annotations

from dataclasses import dataclass
from pathlib import Path

import numpy as np
import pandas as pd
import rasterio
from rasterio.enums import Resampling
from rasterio.transform import from_origin, rowcol, xy
from rasterio.warp import reproject, transform

SEED = 20261202
PREDICTOR_CANDIDATES = (
    "NDVI", "NDBI", "NDWI", "albedo", "built_intensity",
    "SR_B2", "SR_B3", "SR_B4", "SR_B5", "SR_B6", "SR_B7",
)


@dataclass(frozen=True)
class TrainingAssets:
    pixels_path: Path
    rasters_path: Path
    lst_path: Path
    sites_path: Path
    source_sample_count: int
    support_m: float
    aggregated: bool


def raster_band_names(dataset: rasterio.io.DatasetReader) -> list[str]:
    descriptions = [value.strip() if value else "" for value in (dataset.descriptions or [])]
    if not all(descriptions):
        descriptions = [f"band_{index}" for index in range(1, dataset.count + 1)]
    return descriptions


def resample_average(
    source: np.ndarray,
    src_transform,
    src_crs,
    dst_transform,
    dst_crs,
    width: int,
    height: int,
    min_valid_coverage: float = 0.7,
) -> np.ndarray:
    """Average continuous values and mask cells below the valid-area threshold."""
    if not 0.0 <= min_valid_coverage <= 1.0:
        raise ValueError("min_valid_coverage must be between 0 and 1")
    source_values = source.astype("float32")
    valid_source = np.isfinite(source_values).astype("float32")
    coverage = np.zeros((height, width), dtype="float32")
    reproject(
        source=valid_source,
        destination=coverage,
        src_transform=src_transform,
        src_crs=src_crs,
        dst_transform=dst_transform,
        dst_crs=dst_crs,
        dst_nodata=0.0,
        resampling=Resampling.average,
    )
    destination = np.full((height, width), np.nan, dtype="float32")
    reproject(
        source=source_values,
        destination=destination,
        src_transform=src_transform,
        src_crs=src_crs,
        src_nodata=np.nan,
        dst_transform=dst_transform,
        dst_crs=dst_crs,
        dst_nodata=np.nan,
        resampling=Resampling.average,
    )
    destination[coverage < min_valid_coverage] = np.nan
    return destination


def prepare_training_support(
    pixels_path: Path,
    rasters_path: Path,
    lst_path: Path,
    sites_path: Path,
    output_dir: Path,
    target_support_m: float = 100.0,
    min_valid_coverage: float = 0.7,
) -> TrainingAssets:
    """Aggregate 30 m inputs to ~100 m before sampling and model fitting.

    Coarser inputs (such as the 1 km synthetic smoke test) are kept at native
    support; this function never upsamples them to 100 m.
    """
    if not 0.0 <= min_valid_coverage <= 1.0:
        raise ValueError("min_valid_coverage must be between 0 and 1")
    original_pixels = pd.read_csv(pixels_path)
    source_sample_count = len(original_pixels)
    with rasterio.open(rasters_path) as source_predictors:
        if source_predictors.crs is None:
            raise ValueError(f"{rasters_path}: CRS is required for support aggregation")
        source_resolution = min(abs(source_predictors.transform.a), abs(source_predictors.transform.e))
        if source_resolution >= target_support_m:
            return TrainingAssets(
                pixels_path, rasters_path, lst_path, sites_path,
                source_sample_count, float(source_resolution), False,
            )
        if target_support_m <= source_resolution:
            raise ValueError("Target thermal support must be coarser than the input grid")

        band_names = raster_band_names(source_predictors)
        features = [name for name in PREDICTOR_CANDIDATES if name in band_names]
        required = {"NDVI", "NDBI", "NDWI", "albedo", "built_intensity"}
        if not required.issubset(features):
            raise ValueError(f"Predictor raster is missing bands: {', '.join(sorted(required - set(features)))}")
        left = np.floor(source_predictors.bounds.left / target_support_m) * target_support_m
        top = np.ceil(source_predictors.bounds.top / target_support_m) * target_support_m
        width = int(np.ceil((source_predictors.bounds.right - left) / target_support_m))
        height = int(np.ceil((top - source_predictors.bounds.bottom) / target_support_m))
        dst_transform = from_origin(left, top, target_support_m, target_support_m)
        stack = np.stack([
            resample_average(
                source_predictors.read(i, masked=True).astype("float32").filled(np.nan),
                source_predictors.transform,
                source_predictors.crs,
                dst_transform,
                source_predictors.crs,
                width,
                height,
                min_valid_coverage=min_valid_coverage,
            )
            for i in range(1, source_predictors.count + 1)
        ])
        profile = source_predictors.profile.copy()
        profile.update(
            driver="GTiff", transform=dst_transform, width=width, height=height,
            dtype="float32", nodata=-9999.0, compress="deflate",
        )
        aggregated_predictors = output_dir / "training_predictors_100m.tif"
        with rasterio.open(aggregated_predictors, "w", **profile) as destination:
            for index, name in enumerate(band_names, 1):
                destination.write(np.where(np.isfinite(stack[index - 1]), stack[index - 1], -9999.0), index)
                destination.set_band_description(index, name)
            destination.update_tags(
                support_m=target_support_m,
                method="area-weighted average of continuous Landsat L2 grid cells",
                min_valid_coverage=f"{min_valid_coverage:.3f}",
                ST_QA_role="uncertainty layer only; excluded from model features",
            )
        target_crs = source_predictors.crs

    with rasterio.open(lst_path) as source_lst:
        if source_lst.crs != target_crs:
            raise ValueError("Predictor and LST rasters must use the same CRS before aggregation")
        lst = resample_average(
            source_lst.read(1, masked=True).astype("float32").filled(np.nan),
            source_lst.transform,
            source_lst.crs,
            dst_transform,
            target_crs,
            width,
            height,
            min_valid_coverage=min_valid_coverage,
        )
        lst_profile = source_lst.profile.copy()
        lst_profile.update(
            driver="GTiff", transform=dst_transform, width=width, height=height,
            count=1, dtype="float32", nodata=-9999.0, compress="deflate",
        )
        aggregated_lst = output_dir / "training_lst_100m.tif"
        with rasterio.open(aggregated_lst, "w", **lst_profile) as destination:
            destination.write(np.where(np.isfinite(lst), lst, -9999.0), 1)
            destination.set_band_description(1, "LST_C")
            destination.update_tags(
                support_m=target_support_m,
                aggregation="average",
                min_valid_coverage=f"{min_valid_coverage:.3f}",
            )

    valid = np.all(np.isfinite(stack[[band_names.index(name) for name in features]]), axis=0)
    valid &= np.isfinite(lst)
    valid &= stack[band_names.index("NDWI")] <= 0.3
    rows, cols = np.where(valid)
    if not len(rows):
        raise ValueError("No valid land cells remain after native-support aggregation")
    sample_count = min(source_sample_count, len(rows))
    rng = np.random.default_rng(SEED)
    selected = rng.choice(len(rows), sample_count, replace=False)
    sample_rows, sample_cols = rows[selected], cols[selected]
    x_m, y_m = xy(dst_transform, sample_rows, sample_cols, offset="center")
    sample = {name: stack[band_names.index(name), sample_rows, sample_cols] for name in features}
    if "ST_QA" in band_names:
        sample["ST_QA"] = stack[band_names.index("ST_QA"), sample_rows, sample_cols]
    sample.update(
        LST_C=lst[sample_rows, sample_cols],
        x_m=np.asarray(x_m),
        y_m=np.asarray(y_m),
        sample_data_type=str(original_pixels.get("sample_data_type", pd.Series(["real_landsat_scene"])).iloc[0]),
    )
    aggregated_pixels = output_dir / "training_pixels_100m.csv"
    pd.DataFrame(sample).to_csv(aggregated_pixels, index=False)

    sites = pd.read_csv(sites_path, dtype={"site_id": str})
    required_sites = {"site_id", "longitude", "latitude"}
    if not required_sites.issubset(sites.columns):
        raise ValueError(f"Sites CSV must include {', '.join(sorted(required_sites))}")
    xs, ys = transform("EPSG:4326", target_crs, sites.longitude.to_list(), sites.latitude.to_list())
    site_rows, site_cols = rowcol(dst_transform, xs, ys)
    for name in features + (["ST_QA"] if "ST_QA" in band_names else []):
        band_index = band_names.index(name)
        values = []
        for row, col in zip(site_rows, site_cols):
            if 0 <= row < height and 0 <= col < width and np.isfinite(stack[band_index, row, col]):
                values.append(float(stack[band_index, row, col]))
            else:
                values.append(np.nan)
        sites[name] = values
    sites["LST_C"] = [
        float(lst[row, col]) if 0 <= row < height and 0 <= col < width and np.isfinite(lst[row, col]) else np.nan
        for row, col in zip(site_rows, site_cols)
    ]
    aggregated_sites = output_dir / "training_sites_100m.csv"
    sites.to_csv(aggregated_sites, index=False)
    return TrainingAssets(
        aggregated_pixels, aggregated_predictors, aggregated_lst, aggregated_sites,
        source_sample_count, float(target_support_m), True,
    )
