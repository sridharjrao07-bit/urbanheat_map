#!/usr/bin/env python3
"""Train an exploratory pixel-level Landsat LST RF and create map/demo outputs.

Dependencies: numpy, pandas, scikit-learn, rasterio, matplotlib, scipy.
Input samples and sensor measurements must be real exports; the repository's
seed.sql readings are illustrative and are never accepted as validation truth.
"""
from __future__ import annotations

import argparse
from html import escape
import base64
import json
from pathlib import Path

import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
import numpy as np
import pandas as pd
import rasterio
from matplotlib.colors import ListedColormap
from rasterio.enums import Resampling
from rasterio.transform import from_origin
from rasterio.warp import calculate_default_transform, reproject, transform_bounds
from scipy.stats import pearsonr, spearmanr
from sklearn.linear_model import LinearRegression
from sklearn.ensemble import GradientBoostingRegressor, RandomForestRegressor
from sklearn.metrics import mean_squared_error, r2_score
try:
    from .features import PREDICTOR_CANDIDATES, prepare_training_support
    from .spatial_cv import iter_spatial_splits, spatial_block_groups
except ImportError:
    from features import PREDICTOR_CANDIDATES, prepare_training_support
    from spatial_cv import iter_spatial_splits, spatial_block_groups

SEED = 20261202


def rmse(y_true, y_pred):
    return float(np.sqrt(mean_squared_error(y_true, y_pred)))


def pearson_fisher_ci(r, n):
    if n <= 3 or not np.isfinite(r) or abs(r) >= 1:
        return [float("nan"), float("nan")]
    z = np.arctanh(r); margin = 1.96 / np.sqrt(n - 3)
    return [float(np.tanh(z - margin)), float(np.tanh(z + margin))]


def correlation_bootstrap_cis(x, y, n_resamples=10000):
    rng = np.random.default_rng(SEED); pearson_values = []; spearman_values = []
    x = np.asarray(x); y = np.asarray(y)
    for _ in range(n_resamples):
        ix = rng.integers(0, len(x), len(x))
        if np.std(x[ix]) > 0 and np.std(y[ix]) > 0:
            pr = pearsonr(x[ix], y[ix]).statistic
            sr = spearmanr(x[ix], y[ix]).statistic
            if np.isfinite(pr): pearson_values.append(pr)
            if np.isfinite(sr): spearman_values.append(sr)
    def interval(values):
        if not values: return [float("nan"), float("nan")]
        return [float(v) for v in np.quantile(values, [0.025, 0.975])]
    return interval(pearson_values), interval(spearman_values)


def read_stack(path: Path, features: list[str]):
    ds = rasterio.open(path)
    names = [s.strip() for s in (ds.descriptions or [])]
    if not all(names):
        names = [f"band_{i}" for i in range(1, ds.count + 1)]
    missing = sorted(set(features) - set(names))
    if missing:
        ds.close()
        raise ValueError(f"{path}: raster band descriptions missing {missing}; set band names on export")
    arr = np.stack([ds.read(names.index(name) + 1, masked=True).astype("float32").filled(np.nan)
                    for name in features]).astype("float32")
    return ds, arr


def write_map_png(values, valid, path, title, src_ds, cmap="inferno", vmin=None, vmax=None, disclaimer=""):
    # Render web overlays on a 100 m grid to avoid implying 30 m thermal detail.
    left, bottom, right, top = src_ds.bounds
    display_width = int(np.ceil((right - left) / 100.0))
    display_height = int(np.ceil((top - bottom) / 100.0))
    display_transform = from_origin(left, top, 100.0, 100.0)
    display_bounds = (left, top - display_height * 100.0,
                      left + display_width * 100.0, top)
    coarse = np.full((display_height, display_width), np.nan, dtype="float32")
    source = np.where(valid, values, np.nan).astype("float32")
    reproject(source=source, destination=coarse,
        src_transform=src_ds.transform, src_crs=src_ds.crs, src_nodata=np.nan,
        dst_transform=display_transform, dst_crs=src_ds.crs, dst_nodata=np.nan,
        resampling=Resampling.average)
    bounds = transform_bounds(src_ds.crs, "EPSG:4326", *display_bounds)
    dst_transform, dst_width, dst_height = calculate_default_transform(
        src_ds.crs, "EPSG:4326", display_width, display_height, *display_bounds)
    projected = np.full((dst_height, dst_width), np.nan, dtype="float32")
    reproject(source=coarse, destination=projected,
        src_transform=display_transform, src_crs=src_ds.crs, src_nodata=np.nan,
        dst_transform=dst_transform, dst_crs="EPSG:4326", dst_nodata=np.nan,
        resampling=Resampling.bilinear)
    valid = np.isfinite(projected)
    values = projected
    fig, ax = plt.subplots(figsize=(12, 8), dpi=150)
    image = np.ma.masked_where(~valid, values)
    im = ax.imshow(image, extent=[bounds[0], bounds[2], bounds[1], bounds[3]],
                   origin="upper", cmap=cmap, vmin=vmin, vmax=vmax)
    ax.set_axis_off()
    fig.subplots_adjust(left=0, right=1, bottom=0, top=1)
    fig.savefig(path, pad_inches=0, metadata={"Title": title, "Description": disclaimer}); plt.close(fig)


def require_inputs(parser, paths):
    missing = [str(p) for p in paths if not p.is_file()]
    empty = [str(p) for p in paths if p.is_file() and p.stat().st_size == 0]
    if missing or empty:
        parts = []
        if missing: parts.append("missing files: " + ", ".join(missing))
        if empty: parts.append("empty files: " + ", ".join(empty))
        parser.error("; ".join(parts))


def validate_training_inputs(
    pixels_path: Path,
    rasters_path: Path,
    lst_path: Path,
    sites_path: Path,
    sensor_path: Path,
    training_support_m: float = 100.0,
) -> bool:
    """Validate CSV schemas, examples, and raster alignment before any outputs.

    Returns True when the sensor file consists only of explicitly marked
    example rows, which means pilot validation must be skipped.
    """
    if not np.isfinite(training_support_m) or training_support_m <= 0:
        raise ValueError("training_support_m must be a finite positive number")

    pixels = pd.read_csv(pixels_path)
    if pixels.empty:
        raise ValueError(f"Pixel samples are empty: {pixels_path}")
    model_features = [name for name in PREDICTOR_CANDIDATES if name in pixels.columns]
    required_predictors = {"NDVI", "NDBI", "NDWI", "albedo", "built_intensity"}
    missing_predictors = sorted(required_predictors - set(model_features))
    if missing_predictors:
        raise ValueError(f"Pixel CSV is missing required predictor columns: {', '.join(missing_predictors)}")

    scene_schema = {"row", "col", "lst_c"}.issubset(pixels.columns)
    if scene_schema:
        coordinate_columns = ["row", "col"]
        target_column = "lst_c"
    else:
        target_column = "LST_C" if "LST_C" in pixels.columns else "lst_c" if "lst_c" in pixels.columns else None
        coordinate_columns = ["x_m", "y_m"]
        if target_column is None:
            raise ValueError("Pixel CSV must contain row, col, lst_c or x_m, y_m, LST_C columns")
    sample_columns = model_features + coordinate_columns + [target_column]
    numeric = pixels[sample_columns].apply(pd.to_numeric, errors="coerce").to_numpy(dtype="float64")
    usable_rows = np.isfinite(numeric).all(axis=1)
    if int(usable_rows.sum()) < 100:
        raise ValueError("Pixel CSV must contain at least 100 rows with finite required predictors, coordinates, and LST")

    sites = pd.read_csv(sites_path, dtype={"site_id": str})
    required_sites = {"site_id", "longitude", "latitude"}
    missing_sites = sorted(required_sites - set(sites.columns))
    if missing_sites:
        raise ValueError(f"Site CSV is missing required columns: {', '.join(missing_sites)}")
    if sites.empty or sites.site_id.isna().any() or sites.site_id.astype(str).str.strip().eq("").any():
        raise ValueError("Site CSV must contain non-empty site_id values")
    if sites.site_id.duplicated().any():
        raise ValueError("Site CSV site_id values must be unique")
    site_coordinates = sites[["longitude", "latitude"]].apply(pd.to_numeric, errors="coerce").to_numpy(dtype="float64")
    if not np.isfinite(site_coordinates).all():
        raise ValueError("Site CSV longitude and latitude must be finite numbers")

    with rasterio.open(rasters_path) as raster_ds, rasterio.open(lst_path) as lst_ds:
        if raster_ds.crs is None or lst_ds.crs is None:
            raise ValueError("Predictor and LST rasters must both declare a CRS")
        if (
            raster_ds.crs != lst_ds.crs
            or raster_ds.width != lst_ds.width
            or raster_ds.height != lst_ds.height
            or raster_ds.transform != lst_ds.transform
        ):
            raise ValueError("Predictor and LST rasters must share the same grid and transform")
        raster_names = [name.strip() if name else "" for name in (raster_ds.descriptions or [])]
        if not all(raster_names):
            raster_names = [f"band_{index}" for index in range(1, raster_ds.count + 1)]
        missing_bands = sorted(set(model_features) - set(raster_names))
        if missing_bands:
            raise ValueError(f"Predictor raster is missing required bands: {', '.join(missing_bands)}")
        source_resolution = min(abs(raster_ds.transform.a), abs(raster_ds.transform.e))
        if source_resolution >= training_support_m and not ({"LST_C", "lst_c"} & set(sites.columns)):
            raise ValueError("Native-support site CSV must contain LST_C or lst_c")
        if scene_schema:
            row_values = pd.to_numeric(pixels["row"], errors="coerce").to_numpy(dtype="float64")
            col_values = pd.to_numeric(pixels["col"], errors="coerce").to_numpy(dtype="float64")
            fractional_coordinates = ((row_values % 1) != 0) | ((col_values % 1) != 0)
            if np.any(usable_rows & fractional_coordinates):
                raise ValueError("Pixel row and col values must be integers")
            if np.any(usable_rows & ((row_values < 0) | (col_values < 0)
                                     | (row_values >= raster_ds.height) | (col_values >= raster_ds.width))):
                raise ValueError("Pixel row/col falls outside predictor raster")

    sensor = pd.read_csv(sensor_path, dtype={"site_id": str})
    if sensor.empty:
        raise ValueError("Sensor CSV must contain real measurements or explicitly marked example rows")
    if "site_id" not in sensor.columns:
        raise ValueError("Sensor CSV is missing required column: site_id")
    if sensor.site_id.isna().any() or sensor.site_id.astype(str).str.strip().eq("").any():
        raise ValueError("Sensor CSV must contain non-empty site_id values")
    if "is_example" in sensor.columns:
        example_values = sensor.is_example.astype(str).str.strip().str.lower()
        if not example_values.isin({"true", "false", "1", "0"}).all():
            raise ValueError("Sensor CSV is_example values must be true or false")
        example_rows = example_values.isin({"true", "1"})
    else:
        example_rows = pd.Series(False, index=sensor.index)
    if example_rows.any() and not example_rows.all():
        raise ValueError("Sensor CSV mixes example rows with measurements; replace/remove all example rows")
    sensor_examples_only = bool(example_rows.all())
    if sensor_examples_only:
        return True

    if "measured_uhi_c" not in sensor.columns:
        raise ValueError("Sensor CSV is missing required column: measured_uhi_c")
    if sensor.site_id.duplicated().any():
        raise ValueError("Sensor CSV must have at most one row per site_id")
    measured_uhi = pd.to_numeric(sensor["measured_uhi_c"], errors="coerce").to_numpy(dtype="float64")
    if not np.isfinite(measured_uhi).any():
        raise ValueError("Sensor CSV has no finite measured_uhi_c values")
    unknown_sites = sorted(set(sensor.site_id.astype(str)) - set(sites.site_id.astype(str)))
    if unknown_sites:
        raise ValueError(f"Sensor site_id values are missing from site CSV: {', '.join(unknown_sites)}")
    if "measured_lst_c" in sensor.columns:
        pd.to_numeric(sensor["measured_lst_c"], errors="coerce")
    return False


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--pixels", type=Path, required=True, help="GEE pixel_training_samples.csv")
    ap.add_argument("--rasters", type=Path, required=True, help="GEE predictor multiband GeoTIFF")
    ap.add_argument("--lst-raster", type=Path, required=True, help="GEE bengaluru_lst_c.tif")
    ap.add_argument("--sites", type=Path, required=True, help="GEE site_validation_samples.csv")
    ap.add_argument("--sensor", type=Path, required=True, help="Independent sensor CSV: site_id,measured_uhi_c; optional measured_lst_c")
    ap.add_argument("--out", type=Path, default=Path("outputs"))
    ap.add_argument("--trees", type=int, default=400)
    ap.add_argument("--training-support-m", type=float, default=100.0,
                    help="Aggregate finer Landsat grids to the approximate native thermal support; coarser inputs stay native")
    ap.add_argument("--min-valid-coverage", type=float, default=0.7,
                    help="Minimum valid source-area fraction per aggregate cell between 0 and 1 (default: 0.7)")
    args = ap.parse_args()
    require_inputs(ap, [args.pixels, args.rasters, args.lst_raster, args.sites, args.sensor])
    sensor_examples_only = validate_training_inputs(
        args.pixels, args.rasters, args.lst_raster, args.sites, args.sensor,
        training_support_m=args.training_support_m)
    source_pixels_dir = args.pixels.parent
    args.out.mkdir(parents=True, exist_ok=True)

    prepared = prepare_training_support(
        args.pixels, args.rasters, args.lst_raster, args.sites, args.out,
        target_support_m=args.training_support_m,
        min_valid_coverage=args.min_valid_coverage)
    args.pixels = prepared.pixels_path
    args.rasters = prepared.rasters_path
    args.lst_raster = prepared.lst_path
    args.sites = prepared.sites_path

    pixels = pd.read_csv(args.pixels)
    supplied_scene_schema = {"row", "col", "lst_c"}.issubset(pixels.columns)
    if supplied_scene_schema:
        # Scene samples store cell coordinates; QA is retained separately below.
        pixels = pixels.rename(columns={"lst_c": "LST_C"})
        with rasterio.open(args.rasters) as sample_ds:
            rr = pd.to_numeric(pixels["row"], errors="raise").astype(int).to_numpy()
            cc = pd.to_numeric(pixels["col"], errors="raise").astype(int).to_numpy()
            if np.any(rr < 0) or np.any(cc < 0) or np.any(rr >= sample_ds.height) or np.any(cc >= sample_ds.width):
                raise ValueError("Pixel sample row/col falls outside predictor raster")
            xs, ys = rasterio.transform.xy(sample_ds.transform, rr, cc, offset="center")
            pixels["x_m"], pixels["y_m"] = np.asarray(xs), np.asarray(ys)
        pixels["sample_data_type"] = "user_supplied_landsat_scene"
    features = [feature for feature in PREDICTOR_CANDIDATES if feature in pixels.columns]
    required_predictors = {"NDVI", "NDBI", "NDWI", "albedo", "built_intensity"}
    if not required_predictors.issubset(features):
        raise ValueError(f"Pixel CSV needs predictors: {', '.join(sorted(required_predictors))}")
    required = features + ["LST_C", "x_m", "y_m"]
    if not set(required).issubset(pixels.columns):
        raise ValueError(f"Pixel CSV needs columns: {', '.join(required)}")
    optional = [name for name in ("sample_data_type", "ST_QA") if name in pixels.columns]
    pixels = pixels[required + optional].replace([np.inf, -np.inf], np.nan)
    pixels = pixels.dropna(subset=required).reset_index(drop=True)
    if len(pixels) < 100:
        raise ValueError(f"Only {len(pixels)} valid pixel samples; require at least 100 (500+ is preferred)")
    def new_model():
        return RandomForestRegressor(n_estimators=args.trees, min_samples_leaf=3,
            max_features=0.8, n_jobs=1, random_state=SEED)
    split_rows = []
    primary_oof = np.full(len(pixels), np.nan)
    primary_mean = np.full(len(pixels), np.nan)
    primary_ndvi = np.full(len(pixels), np.nan)
    primary_with_st_qa = np.full(len(pixels), np.nan)
    block_m = 5000
    groups = spatial_block_groups(pixels.x_m, pixels.y_m, block_m)
    n_folds = min(5, int(groups.nunique()))
    if n_folds < 5:
        raise ValueError("5 km spatial cross-validation needs at least five distinct blocks; increase pixel coverage.")
    oof = np.full(len(pixels), np.nan)
    mean_oof = np.full(len(pixels), np.nan)
    ndvi_oof = np.full(len(pixels), np.nan)
    linear_all_oof = np.full(len(pixels), np.nan)
    gradient_boosting_oof = np.full(len(pixels), np.nan)
    with_st_qa_oof = np.full(len(pixels), np.nan)
    fold_count = 0
    for train_idx, test_idx in iter_spatial_splits(
            pixels[features], pixels.LST_C, groups, n_folds):
        candidate = new_model()
        x_train = pixels.iloc[train_idx][features].to_numpy()
        x_test = pixels.iloc[test_idx][features].to_numpy()
        candidate.fit(x_train, pixels.iloc[train_idx].LST_C.to_numpy())
        oof[test_idx] = candidate.predict(x_test)
        mean_oof[test_idx] = float(pixels.iloc[train_idx].LST_C.mean())
        linear = LinearRegression().fit(pixels.iloc[train_idx][["NDVI"]], pixels.iloc[train_idx].LST_C)
        ndvi_oof[test_idx] = linear.predict(pixels.iloc[test_idx][["NDVI"]])
        linear_all = LinearRegression().fit(pixels.iloc[train_idx][features], pixels.iloc[train_idx].LST_C)
        linear_all_oof[test_idx] = linear_all.predict(pixels.iloc[test_idx][features])
        booster = GradientBoostingRegressor(
            n_estimators=150, learning_rate=0.05, max_depth=2,
            min_samples_leaf=3, random_state=SEED)
        booster.fit(pixels.iloc[train_idx][features], pixels.iloc[train_idx].LST_C)
        gradient_boosting_oof[test_idx] = booster.predict(pixels.iloc[test_idx][features])
        if "ST_QA" in pixels.columns and pixels.ST_QA.notna().all():
            qa_features = features + ["ST_QA"]
            qa_model = new_model()
            qa_model.fit(
                pixels.iloc[train_idx][qa_features].to_numpy(),
                pixels.iloc[train_idx].LST_C.to_numpy())
            with_st_qa_oof[test_idx] = qa_model.predict(
                pixels.iloc[test_idx][qa_features].to_numpy())
        fold_count += 1
    split_rows.append({"block_size_m": block_m, "block_count": int(groups.nunique()),
        "fold_count": fold_count, "oof_n": int(np.isfinite(oof).sum()),
        "RF_R2": float(r2_score(pixels.LST_C, oof)), "RF_RMSE_C": rmse(pixels.LST_C, oof)})
    primary_oof = oof; primary_mean = mean_oof; primary_ndvi = ndvi_oof
    primary_linear_all = linear_all_oof
    primary_gradient_boosting = gradient_boosting_oof
    primary_with_st_qa = with_st_qa_oof
    pd.DataFrame(split_rows).to_csv(args.out / "spatial_block_sensitivity.csv", index=False)
    model = new_model()
    # Refit on all pixel training samples only after cross-validation metrics are locked.
    model.fit(pixels[features].to_numpy(), pixels.LST_C.to_numpy())
    sample_type = str(pixels.iloc[0].get("sample_data_type", "real_gee_export"))
    acquisition_path = source_pixels_dir / "acquisition_metadata.json"
    acquisition = json.loads(acquisition_path.read_text(encoding="utf-8")) if acquisition_path.is_file() else None
    provenance_status = (
        "Synthetic smoke-test data generated by analysis/create_synthetic_smoke_data.py; not Bengaluru observations."
        if sample_type == "synthetic_smoke_test" else
        "Scene details were transcribed from the user-supplied Planetary Computer acquisition log and archive provenance note; source item metadata were not independently re-queried."
        if acquisition else "User-supplied Landsat-labeled archive; scene ID, acquisition date, cloud cover, and catalog metadata are unverified."
    )
    disclaimers = {
        "model_attribution": "Feature importance is model attribution, not causal.",
        "validation": "Pilot-scale validation, n=10 expected; pixel holdout is not independent field validation.",
        "scenario": "Model sensitivity, not cooling forecast.",
        "dataset": "Synthetic smoke-test run, not Bengaluru results." if sample_type == "synthetic_smoke_test" else "Real-data status depends on source provenance; do not use seed.sql observations."
    }
    metrics = {"seed": SEED, "dataset_type": sample_type, "cv_type": "GroupKFold by projected spatial blocks",
        "source_pixel_sample_n": prepared.source_sample_count,
        "pixel_sample_n": int(len(pixels)), "spatial_holdout_n": int(len(pixels)),
        "training_support_m": prepared.support_m,
        "support_aggregation_applied": prepared.aggregated,
        "acquisition": acquisition,
        "spatial_holdout_R2": float(r2_score(pixels.LST_C, primary_oof)),
        "spatial_holdout_RMSE_C": rmse(pixels.LST_C, primary_oof),
        "city_mean_baseline_R2": float(r2_score(pixels.LST_C, primary_mean)),
        "city_mean_baseline_RMSE_C": rmse(pixels.LST_C, primary_mean),
        "NDVI_only_linear_baseline_R2": float(r2_score(pixels.LST_C, primary_ndvi)),
        "NDVI_only_linear_baseline_RMSE_C": rmse(pixels.LST_C, primary_ndvi),
        "spatial_block_size_m": 5000, "provenance_status": provenance_status,
        "model_comparison_5km": {
            "random_forest": {"R2": float(r2_score(pixels.LST_C, primary_oof)), "RMSE_C": rmse(pixels.LST_C, primary_oof)},
            "linear_all_features": {"R2": float(r2_score(pixels.LST_C, primary_linear_all)), "RMSE_C": rmse(pixels.LST_C, primary_linear_all)},
            "gradient_boosting": {"R2": float(r2_score(pixels.LST_C, primary_gradient_boosting)), "RMSE_C": rmse(pixels.LST_C, primary_gradient_boosting)},
            "linear_NDVI_only": {"R2": float(r2_score(pixels.LST_C, primary_ndvi)), "RMSE_C": rmse(pixels.LST_C, primary_ndvi)},
            "city_mean": {"R2": float(r2_score(pixels.LST_C, primary_mean)), "RMSE_C": rmse(pixels.LST_C, primary_mean)}
        },
        "st_qa_sensitivity_comparison": ({
            "without_ST_QA": {"R2": float(r2_score(pixels.LST_C, primary_oof)), "RMSE_C": rmse(pixels.LST_C, primary_oof)},
            "with_ST_QA": {"R2": float(r2_score(pixels.LST_C, primary_with_st_qa)), "RMSE_C": rmse(pixels.LST_C, primary_with_st_qa)},
            "interpretation": "ST_QA is a surface-temperature uncertainty layer, not a physical driver; it is excluded from the production model and model attribution."
        } if "ST_QA" in pixels.columns and np.isfinite(primary_with_st_qa).all() else {
            "status": "not_available", "reason": "All pixel rows need finite ST_QA for a matched sensitivity comparison."
        }),
        "model_features": features,
        "uncertainty_features_excluded": ["ST_QA"],
        "feature_importances": {str(k): float(v) for k, v in zip(features, model.feature_importances_)},
        "disclaimer": {**disclaimers, "metric": "Spatial-holdout metrics reproduce same-scene Landsat LST; not ground truth."},
        "note": "Pixel holdout scores assess reproduction of same-scene Landsat LST, not independent sensor accuracy."}
    (args.out / "metrics.json").write_text(json.dumps(metrics, indent=2), encoding="utf-8")
    importance = pd.DataFrame({"feature": features, "importance": model.feature_importances_}).sort_values("importance", ascending=True)
    importance.to_csv(args.out / "importance.csv", index=False)
    fig, ax = plt.subplots(figsize=(9, 6)); ax.barh(importance.feature, importance.importance, color="#226b66")
    ax.set_title("RF model attribution, not causal"); ax.set_xlabel("Impurity importance (pixel holdout)")
    fig.tight_layout(); fig.savefig(args.out / "feature_importance.png", dpi=160,
        metadata={"Description": disclaimers["model_attribution"]}); plt.close(fig)

    ds, stack = read_stack(args.rasters, features)
    # Exclude the heuristic water class (NDWI > 0.3) from RF training and
    # extrapolated predictions; the standalone Landsat LST layer remains intact.
    valid = np.all(np.isfinite(stack), axis=0) & (stack[features.index("NDWI")] <= 0.3)
    prediction = np.full(valid.shape, np.nan, dtype="float32")
    flat = stack.reshape(len(features), -1).T
    prediction_indexes = np.flatnonzero(valid.ravel())
    for start in range(0, len(prediction_indexes), 25_000):
        ix = prediction_indexes[start:start + 25_000]
        prediction.ravel()[ix] = model.predict(flat[ix]).astype("float32")
    profile = ds.profile.copy(); profile.update(count=1, dtype="float32", nodata=-9999, compress="deflate")
    with rasterio.open(args.out / "prediction.tif", "w", **profile) as dst:
        dst.write(np.where(valid, prediction, -9999).astype("float32"), 1); dst.set_band_description(1, "predicted_LST_C")

    # NDVI is perturbed additively. This is a model sensitivity, not a land-cover
    # conversion or cooling forecast; update its derived built_intensity.
    ndvi_delta = None
    built_idx = features.index("built_intensity") if "built_intensity" in features else None
    ndvi_idx = features.index("NDVI")
    changed = stack.copy()
    changed_ndvi = np.clip(stack[ndvi_idx] + 0.10, -1.0, 1.0)
    changed[ndvi_idx] = changed_ndvi
    if built_idx is not None:
        changed[built_idx] = stack[features.index("NDBI")] - changed_ndvi
    changed_pred = np.full(valid.shape, np.nan, dtype="float32")
    changed_flat = changed.reshape(len(features), -1).T
    for start in range(0, len(prediction_indexes), 25_000):
        ix = prediction_indexes[start:start + 25_000]
        changed_pred.ravel()[ix] = model.predict(changed_flat[ix]).astype("float32")
    ndvi_delta = changed_pred - prediction
    delta = ndvi_delta
    with rasterio.open(args.out / "ndvi_plus0_10_delta_c.tif", "w", **profile) as dst:
        dst.write(np.where(valid, delta, -9999).astype("float32"), 1); dst.set_band_description(1, "NDVI_plus_0_10_model_sensitivity_delta_C")
    effects = {"dataset_type": sample_type,
        "scenario": "Additive NDVI +0.10, clipped to [-1,1]; built_intensity recomputed as NDBI - NDVI",
        "mean_predicted_delta_C": float(np.nanmean(delta)),
        "median_predicted_delta_C": float(np.nanmedian(delta)),
        "mean_negative_sensitivity_C": float(np.nanmean(np.maximum(-delta, 0))),
        "fraction_pixels_with_negative_sensitivity": float(np.nanmean(delta < 0)),
        "interpretation": "Model sensitivity, not cooling forecast; NDBI and albedo remain observed, so this is not a physical land-cover conversion. Off-support RF outputs are not interpreted.",
        "disclaimer": disclaimers["scenario"]}
    (args.out / "ndvi_scenario_metrics.json").write_text(json.dumps(effects, indent=2), encoding="utf-8")
    bounds = transform_bounds(ds.crs, "EPSG:4326", *ds.bounds)
    map_disclaimer = "100 m display aggregation. RF model attribution, not causal; water is masked from RF predictions."
    lst_cmap = ListedColormap(["#313695", "#74add1", "#ffffbf", "#f46d43", "#a50026"])
    write_map_png(prediction, valid, args.out / "prediction.png", "Modeled LST (RF)", ds,
                  cmap=lst_cmap, vmin=20, vmax=45, disclaimer=map_disclaimer)
    sites = pd.read_csv(args.sites, dtype={"site_id": str})
    if "lst_c" in sites and "LST_C" not in sites:
        sites = sites.rename(columns={"lst_c": "LST_C"})
    sensor = pd.read_csv(args.sensor, dtype={"site_id": str})
    skip_pilot = sensor_examples_only
    if skip_pilot:
        print("No real sensor data supplied. Pilot validation skipped. Pixel-level metrics only.")
        sensor = sensor.iloc[0:0].copy()
    merged = sites.merge(sensor, on="site_id", how="inner", validate="one_to_one")
    # Satellite anomaly is relative to valid city pixels for this composite.
    with rasterio.open(args.lst_raster) as lst_ds:
        lst_ma = lst_ds.read(1, masked=True).filled(np.nan).astype("float32")
        if lst_ma.shape != prediction.shape or lst_ds.transform != ds.transform:
            raise ValueError("LST and predictor rasters must share the same grid and transform")
        # City mean includes all valid Landsat LST pixels, including water;
        # water is masked only from RF fit/prediction, not from satellite context.
        lst_valid = np.isfinite(lst_ma)
        city_mean = float(np.nanmean(lst_ma[lst_valid]))
    if "LST_C" in merged:
        merged["satellite_lst_anomaly_c"] = merged.LST_C - city_mean
        merged["rf_predicted_lst_c"] = model.predict(merged[features].to_numpy()) if len(merged) else pd.Series(dtype=float)
    else:
        raise ValueError("Site validation CSV must contain LST_C")
    if "is_example" in sensor and sensor["is_example"].astype(str).str.lower().eq("true").any():
        raise ValueError("Sensor CSV still contains example rows; replace them and set is_example=false.")
    if "measured_uhi_c" not in merged:
        raise ValueError("Sensor CSV must contain measured_uhi_c")
    merged = merged.dropna(subset=["measured_uhi_c", "LST_C"])
    merged.to_csv(args.out / "site_validation_results.csv", index=False)
    if len(merged) >= 3:
        pr, pp = pearsonr(merged.measured_uhi_c, merged.satellite_lst_anomaly_c)
        sr, sp = spearmanr(merged.measured_uhi_c, merged.satellite_lst_anomaly_c)
    else:
        pr = pp = sr = sp = float("nan")
    if len(merged) >= 3:
        pearson_ci, spearman_ci = correlation_bootstrap_cis(merged.measured_uhi_c, merged.satellite_lst_anomaly_c)
    else:
        pearson_ci = spearman_ci = [float("nan"), float("nan")]
    pearson_fisher = pearson_fisher_ci(pr, len(merged))
    validation = {"n": int(len(merged)), "label": "Pilot-scale validation; independent site count, n=10 expected",
        "dataset_type": sample_type,
        "pearson_r": float(pr), "pearson_p": float(pp), "spearman_rho": float(sr), "spearman_p": float(sp),
        "pearson_r_95pct_bootstrap_ci": pearson_ci,
        "pearson_r_95pct_fisher_ci": pearson_fisher,
        "spearman_rho_95pct_bootstrap_ci": spearman_ci,
        "satellite_city_mean_lst_c": city_mean,
        "warning": "Ground UHI is generally an air-temperature anomaly; satellite LST anomaly is surface temperature. Correlation is exploratory and RMSE is withheld unless measured_lst_c is supplied and commensurate.",
        "disclaimer": {**disclaimers, "validation": f"Pilot-scale validation, n={len(merged)}; not citywide accuracy."}}
    if skip_pilot:
        validation = {"status": "skipped", "n": 0,
            "reason": "No real sensor data supplied. Pilot validation skipped. Pixel-level metrics only.",
            "dataset_type": sample_type,
            "disclaimer": {**disclaimers, "validation": "Pilot-scale validation, n=10; no real field data supplied."}}
    if "measured_lst_c" in merged:
        comparable = merged.dropna(subset=["measured_lst_c", "rf_predicted_lst_c"])
        target_ok = ("measurement_type" in comparable and
                     comparable.measurement_type.astype(str).str.lower().eq("surface_temperature").all())
        if len(comparable) >= 2 and target_ok:
            validation["rf_vs_sensor_lst_RMSE_C"] = rmse(comparable.measured_lst_c, comparable.rf_predicted_lst_c)
            validation["rf_vs_sensor_lst_R2"] = float(r2_score(comparable.measured_lst_c, comparable.rf_predicted_lst_c))
            validation["rf_sensor_lst_n"] = int(len(comparable))
            validation["rmse_unit_check_warning"] = "Input is suffixed _c; user must confirm measured_lst_c is Celsius and commensurate with Landsat surface temperature."
            print("WARNING: confirm measured_lst_c is Celsius and commensurate with radiometric Landsat surface temperature before interpreting RMSE.")
        elif len(comparable):
            validation["rmse_withheld_reason"] = "measurement_type is not surface_temperature; ground air/UHI and satellite LST are not commensurate."
            print("WARNING: RMSE withheld because sensor measurement_type is not surface_temperature.")
    (args.out / "validation_metrics.json").write_text(json.dumps(validation, indent=2), encoding="utf-8")
    fig, ax = plt.subplots(figsize=(7, 6)); ax.scatter(merged.measured_uhi_c, merged.satellite_lst_anomaly_c, c="#d56a3a")
    for _, row in merged.iterrows(): ax.annotate(str(row.site_id), (row.measured_uhi_c, row.satellite_lst_anomaly_c), xytext=(4, 3), textcoords="offset points")
    ax.set_xlabel("Measured ground UHI (°C; sensor air-temperature anomaly)"); ax.set_ylabel("Satellite LST anomaly (°C; surface temperature)")
    if skip_pilot:
        ax.clear(); ax.axis("off")
        ax.text(.5, .56, "VALIDATION SKIPPED", ha="center", va="center", fontsize=20, weight="bold")
        ax.text(.5, .42, "No real sensor data supplied.\nPilot validation skipped. Pixel-level metrics only.", ha="center", va="center")
        ax.set_title("Pilot-scale validation, n=10 expected; no field data")
    else:
        ax.set_title(f"Pilot-scale validation (n={len(merged)})\nPearson r={pr:.2f} (95% CI {pearson_ci[0]:.2f}, {pearson_ci[1]:.2f}); Spearman ρ={sr:.2f} (95% bootstrap CI {spearman_ci[0]:.2f}, {spearman_ci[1]:.2f})")
    fig.tight_layout(); fig.savefig(args.out / "pilot_scatter.png", dpi=160,
        metadata={"Description": disclaimers["validation"]})
    plt.close(fig)
    (args.out / "pilot_validation.json").write_text(json.dumps(validation, indent=2), encoding="utf-8")

    write_map_png(lst_ma, lst_valid, args.out / "bengaluru_lst_c.png", "Satellite LST", ds, cmap=lst_cmap, vmin=20, vmax=45,
                  disclaimer="Satellite-derived surface = spatial context. Site coordinates are examples, not measured ground truth.")
    with rasterio.open(args.out / "scenario_ndvi_plus0_10.tif", "w", **profile) as dst:
        dst.write(np.where(valid, delta, -9999).astype("float32"), 1)
        dst.set_band_description(1, "NDVI_plus_0_10_model_sensitivity_delta_C")
    write_map_png(delta, valid, args.out / "scenario_ndvi_plus0_10.png",
                  "NDVI +0.10 model sensitivity, not cooling forecast", ds,
                  cmap="coolwarm", vmin=-2, vmax=2, disclaimer=disclaimers["scenario"])
    export_offline_demo(args.out, sites, bounds, effects, metrics, validation)
    ds.close()
    print(json.dumps({"metrics": metrics, "validation": validation, "ndvi_scenario": effects}, indent=2))


def export_offline_demo(out: Path, sites: pd.DataFrame, bounds, effects, metrics, validation):
    resource_map = Path(__file__).resolve().parents[1] / "src/main/resources/map/leaflet"
    leaflet_css = (resource_map / "leaflet.css").read_text(encoding="utf-8")
    leaflet_js = (resource_map / "leaflet.js").read_text(encoding="utf-8")
    for icon in ("layers.png", "layers-2x.png"):
        encoded = base64.b64encode((resource_map / "images" / icon).read_bytes()).decode("ascii")
        leaflet_css = leaflet_css.replace(f"url(images/{icon})", f"url(data:image/png;base64,{encoded})")
    def data_url(name):
        raw = (out / name).read_bytes()
        return "data:image/png;base64," + base64.b64encode(raw).decode("ascii")
    data_banner = format_acquisition_banner(metrics)
    raster_support_note = (
        "Synthetic source raster uses 1 km cells; the PNG is resampled to the display grid and contains no real thermal detail."
        if effects.get("dataset_type") == "synthetic_smoke_test" else
        "Landsat thermal native support is approximately 100 m; the 30 m export grid is resampled and the PNG is aggregated to 100 m."
    )
    points = []
    for _, row in sites.iterrows():
        if "longitude" in row and "latitude" in row:
            points.append({"id": row.site_id, "name": row.get("name", row.site_id),
                "type": row.get("area_type", "Unknown"), "lat": float(row.latitude), "lon": float(row.longitude),
                "uhi": (float(row.measured_uhi_c) if "measured_uhi_c" in row and pd.notna(row.measured_uhi_c) else None),
                "example": bool(row.get("is_example", False))})
    synthetic_metrics_path = Path(__file__).resolve().parents[1] / "outputs/synthetic/metrics.json"
    if synthetic_metrics_path.is_file():
        synthetic_metrics = json.loads(synthetic_metrics_path.read_text(encoding="utf-8"))
        synthetic_summary = (f"{format_metric_summary(synthetic_metrics, 'Synthetic smoke-test')} "
                             "Synthetic only; not Bengaluru results.")
    else:
        synthetic_summary = "Synthetic metrics unavailable; no synthetic metrics.json was found."
    sensor_limitation_text = "Ground validation: pipeline wired and tested on synthetic held-out sites. No field sensor data was collected in this build cycle. The 10-site comparison slot accepts real measurements via analysis/sensor_measurements.csv; the field campaign is the immediate next step."
    methodology_limitations = [
        "City heterogeneity, sensor mismatch, clouds, seasonal composition, and proxy limitations mean modest RF R² (approximately 0.55–0.64 is a planning expectation, not a project result) is plausible and should be reported without smoothing away error.",
        "Ten ground points validate a pilot only; they do not establish the accuracy of every city pixel.",
        "Satellite LST is radiometric surface temperature, not air temperature or human heat exposure.",
        "Pixel RF is a correlational spectral reconstruction, not causal attribution. Feature importance and NDVI perturbation are not intervention effects.",
        "Landsat thermal data are coarser in native support than the 30 m output grid; clouds, emissivity, atmospheric correction, view time, and compositing affect the product.",
        "A seasonal/annual median combines dates and should not be interpreted as a simultaneous city snapshot. Restrict date range and season to match the question and sensor dates.",
        "The city boundary and monitored-site coordinates must be authoritative. The included database seed sites are examples only.",
    ]
    limitations_html = "".join(f"<li>{escape(item)}</li>" for item in methodology_limitations)
    limitations_html += f"<li>{escape(sensor_limitation_text)}</li>"
    html = f'''<!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Bengaluru heat pilot — offline demo</title><style>{leaflet_css}</style><style>body{{margin:0;font:15px system-ui;background:#101820;color:#edf2ef}}header{{padding:16px 22px}}.notice{{background:#6e4b16;padding:10px 16px}}main{{display:grid;grid-template-columns:minmax(0,2fr) minmax(300px,1fr);gap:12px;padding:12px}}section{{background:#17232b;border-radius:8px;padding:14px}}#map{{height:540px;background:#222}}label{{margin-right:12px}}small{{color:#c2cfca}}@media(max-width:800px){{main{{grid-template-columns:1fr}}}}</style>
<header><h1>Bengaluru urban heat — pilot</h1><small>Offline static export. Raster and chart assets embedded; no Java, Supabase, map tiles, or network required.</small></header>
<div class="notice">{data_banner}<br>Satellite-derived surface = spatial context. Example site coordinates are not ground measurements. Not a substitute for field measurement.</div>
<main><section><h2>Surface context</h2><label>Opacity <input id="opacity" type="range" min="0" max="100" value="85"></label><div id="map"></div><small>{raster_support_note} Geographic bounds: {bounds[1]:.4f}°N, {bounds[0]:.4f}°E to {bounds[3]:.4f}°N, {bounds[2]:.4f}°E</small></section>
<section><h2>Model metrics</h2><p>{escape(format_metric_summary(metrics, 'Current pipeline run'))} Spatial holdout measures same-scene raster reconstruction, not independent field validation.</p><h2>Pilot validation</h2><img style="width:100%" src="{data_url('pilot_scatter.png')}"><p>Feature importance — model attribution, not causal</p><img style="width:100%" src="{data_url('feature_importance.png')}"><p>Additive NDVI +0.10 model sensitivity, not a cooling forecast: ΔLST {effects['mean_predicted_delta_C']:.2f} °C</p><img style="width:100%" src="{data_url('scenario_ndvi_plus0_10.png')}"><div id="site-list"></div><details><summary>Synthetic smoke test</summary><p>{synthetic_summary}</p></details><details><summary>Limitations</summary><ul>{limitations_html}</ul></details></section></main>
<script>{leaflet_js}</script><script>const bounds=[[{bounds[1]},{bounds[0]}],[{bounds[3]},{bounds[2]}]];const map=L.map('map',{{zoomControl:true,attributionControl:false}}).fitBounds(bounds);const predicted=L.imageOverlay("{data_url('prediction.png')}",bounds,{{opacity:.85}});const landsat=L.imageOverlay("{data_url('bengaluru_lst_c.png')}",bounds,{{opacity:.85}});const ground=L.featureGroup();const pts={json.dumps(points)};for(const p of pts){{const marker=L.circleMarker([p.lat,p.lon],{{radius:6,color:'#102b2a',weight:2,fillColor:'#20d4b3',fillOpacity:1}});const tip=document.createElement('span');tip.textContent=p.uhi===null?`${{p.name}} | Example location; no field measurement | Area type: ${{p.type}}`:`${{p.name}} | Measured UHI: ${{p.uhi.toFixed(2)}} °C | Area type: ${{p.type}}`;marker.bindTooltip(tip).addTo(ground)}}L.control.layers(null,{{'Modeled LST (RF)':predicted,'Satellite LST':landsat,'Example site coordinates (not field measurements)':ground}},{{collapsed:false}}).addTo(map);const legend=L.control({{position:'bottomright'}});legend.onAdd=()=>{{const d=L.DomUtil.create('div');d.style.cssText='background:white;padding:8px;font:12px system-ui';d.innerHTML='<div>Surface temperature (°C)</div><div style="width:170px;height:10px;background:linear-gradient(90deg,#313695,#74add1,#ffffbf,#f46d43,#a50026)"></div><div style="display:flex;justify-content:space-between"><span>20</span><span>45</span></div>';return d}};legend.addTo(map);const disclaimer=L.control({{position:'bottomleft'}});disclaimer.onAdd=()=>{{const d=L.DomUtil.create('div');d.style.cssText='max-width:430px;background:#fff;padding:8px;font:13px system-ui';d.textContent='Satellite-derived surface is spatial context. Site markers are examples; no field measurements were collected.';return d}};disclaimer.addTo(map);predicted.addTo(map);ground.addTo(map);document.getElementById('opacity').oninput=e=>{{predicted.setOpacity(e.target.value/100);landsat.setOpacity(e.target.value/100)}};const list=document.getElementById('site-list');const heading=document.createElement('h3');heading.textContent='Example site coordinates (no field measurements)';list.appendChild(heading);for(const p of pts){{const line=document.createElement('p');line.textContent=`${{p.name}} — ${{p.type}} — example coordinate; no measured UHI`;list.appendChild(line)}}</script>'''
    repo_root = Path(__file__).resolve().parents[1]
    demo_path = repo_root / "outputs/offline_demo.html" if out.resolve() == (repo_root / "outputs/real").resolve() else out / "offline_demo.html"
    demo_path.write_text(html, encoding="utf-8")
def format_metric_summary(metrics: dict, label: str) -> str:
    """Format comparable scores from a pipeline metrics.json payload."""
    return (
        f"{label}: RF spatial-holdout R² {metrics['spatial_holdout_R2']:.3f} / "
        f"RMSE {metrics['spatial_holdout_RMSE_C']:.3f} °C; NDVI-only R² "
        f"{metrics['NDVI_only_linear_baseline_R2']:.3f} / RMSE "
        f"{metrics['NDVI_only_linear_baseline_RMSE_C']:.3f} °C; city-mean R² "
        f"{metrics['city_mean_baseline_R2']:.3f} / RMSE "
        f"{metrics['city_mean_baseline_RMSE_C']:.3f} °C."
    )


def format_acquisition_banner(metrics: dict) -> str:
    """Render acquisition metadata without assuming optional fields exist."""
    if metrics.get("dataset_type") == "synthetic_smoke_test":
        return "SYNTHETIC SMOKE-TEST RUN — NOT BENGALURU RESULTS. The markers and values below are simulated."
    acquisition = metrics.get("acquisition")
    if not isinstance(acquisition, dict) or not acquisition:
        return ("User-supplied Landsat-labeled archive; scene ID, date, cloud cover, and acquisition source "
                "are unverified. Ground validation skipped — no field sensor data in this build cycle.")
    scene_id = acquisition.get("scene_id") or "scene ID unavailable"
    date = acquisition.get("date") or "date unavailable"
    cloud = acquisition.get("cloud_cover_percent")
    cloud_text = f"{cloud}%" if cloud is not None else "cloud cover unavailable"
    missing = any(acquisition.get(key) is None for key in ("scene_id", "date", "cloud_cover_percent"))
    provenance = " (incomplete supplied acquisition metadata)" if missing else " (user-supplied acquisition log)"
    return (f"Real Landsat scene {scene_id}, acquired {date}, {cloud_text}{provenance}. "
            "Ground validation skipped — no field sensor data in this build cycle.")


if __name__ == "__main__":
    main()
