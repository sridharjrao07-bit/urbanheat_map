#!/usr/bin/env python3
"""Compute 500 m Landsat land-cover and OSM road-network proxies for stations.

All buffers, lengths, and areas use EPSG:32643. Landsat fractions use the
already-scaled NDVI/NDBI predictor bands from the acquired Landsat scene; no
emissivity correction is involved. OSM traffic is a road-class capacity proxy,
not observed traffic volume. Values are written to a CSV with provenance.

Run from the repository root:
  python analysis/compute_station_proxies.py

Use --landsat-only to produce the Landsat fractions when OSM is unreachable;
road metrics are then blank and the output is explicitly marked partial.
"""
from __future__ import annotations

import argparse
import csv
import json
import math
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

import numpy as np
import rasterio
from affine import Affine
from pyproj import Transformer
from rasterio.enums import Resampling
from rasterio.features import geometry_mask
from rasterio.windows import from_bounds
from shapely.geometry import LineString, MultiLineString, Point, mapping, shape
from shapely.ops import unary_union

ROOT = Path(__file__).resolve().parents[1]
DEFAULT_RASTER = ROOT / "data/real/bengaluru_predictors_30m.tif"
DEFAULT_SITES = ROOT / "data/real/openaq_station_locations.csv"
DEFAULT_OUT = ROOT / "data/real/openaq_station_site_profiles.csv"
CRS = "EPSG:32643"
BUFFER_M = 500.0
OVERSAMPLE = 10
NDVI_THRESHOLD = 0.25
NDBI_THRESHOLD = 0.0
MAX_WEIGHTED_DENSITY_M_PER_HA = 450.0
OVERPASS_URLS = (
    "https://overpass-api.de/api/interpreter",
    "https://overpass.kumi.systems/api/interpreter",
)

ROW_HALF_WIDTH_M = {
    "motorway": 14.0, "motorway_link": 7.0, "trunk": 12.0,
    "trunk_link": 6.0, "primary": 9.0, "primary_link": 5.0,
    "secondary": 7.0, "secondary_link": 4.5, "tertiary": 5.5,
    "tertiary_link": 4.0, "residential": 4.0, "unclassified": 4.0,
    "service": 2.5,
}
TRAFFIC_WEIGHTS = {
    "motorway": 1.00, "motorway_link": 0.85, "trunk": 0.95,
    "trunk_link": 0.80, "primary": 0.80, "primary_link": 0.65,
    "secondary": 0.60, "secondary_link": 0.50, "tertiary": 0.40,
    "tertiary_link": 0.35, "residential": 0.15, "unclassified": 0.15,
    "service": 0.10,
}

AREA_TYPES = {
    "OA6984": ("Green/Reference", True, "Reference proxy; institutional/lake context; not a field-verified land-cover label."),
    "OA6975": ("Commercial", False, "Commercial/transit corridor classification supplied for this station."),
    "OA6973": ("Residential", False, "Residential neighborhood classification supplied for this station."),
}


def read_sites(path: Path) -> list[dict[str, Any]]:
    with path.open(newline="", encoding="utf-8-sig") as stream:
        rows = list(csv.DictReader(stream))
    if not rows:
        raise ValueError(f"No station rows in {path}")
    required = {"location_code", "name", "latitude", "longitude"}
    if not required.issubset(rows[0]):
        raise ValueError(f"{path} must contain {', '.join(sorted(required))}")
    return [r for r in rows if r["location_code"] in AREA_TYPES]


def landsat_grid(
    raster_path: Path, lon: float, lat: float
) -> tuple[np.ndarray, np.ndarray, np.ndarray, Affine, tuple[int, int], Any, Any, dict[str, Any]]:
    to_utm = Transformer.from_crs("EPSG:4326", CRS, always_xy=True)
    x, y = to_utm.transform(lon, lat)
    buffer = Point(x, y).buffer(BUFFER_M, quad_segs=128)
    with rasterio.open(raster_path) as ds:
        if ds.crs is None:
            raise ValueError(f"{raster_path} has no CRS")
        desc = [d or "" for d in ds.descriptions]
        try:
            ndvi_band, ndbi_band = desc.index("NDVI") + 1, desc.index("NDBI") + 1
        except ValueError as exc:
            raise ValueError(f"Expected NDVI and NDBI bands; found {desc}") from exc
        project = Transformer.from_crs(CRS, ds.crs, always_xy=True)
        geom = buffer
        if str(ds.crs) != CRS:
            from shapely.ops import transform as transform_geom

            geom = transform_geom(project.transform, buffer)
        minx, miny, maxx, maxy = geom.bounds
        window = from_bounds(minx, miny, maxx, maxy, ds.transform).round_offsets().round_lengths()
        window = window.intersection(rasterio.windows.Window(0, 0, ds.width, ds.height))
        if window.width <= 0 or window.height <= 0:
            raise ValueError("Station buffer does not intersect the Landsat raster")
        out_shape = (int(window.height) * OVERSAMPLE, int(window.width) * OVERSAMPLE)
        transform = ds.window_transform(window) * Affine.scale(1 / OVERSAMPLE)
        ndvi = ds.read(ndvi_band, window=window, out_shape=out_shape, resampling=Resampling.nearest, masked=True).astype("float32").filled(np.nan)
        ndbi = ds.read(ndbi_band, window=window, out_shape=out_shape, resampling=Resampling.nearest, masked=True).astype("float32").filled(np.nan)
        inside = geometry_mask([mapping(geom)], out_shape=out_shape, transform=transform, invert=True)
        valid = inside & np.isfinite(ndvi) & np.isfinite(ndbi)
        total = int(valid.sum())
        if total == 0:
            raise ValueError("No valid Landsat predictor pixels in the station buffer")
        vegetation = valid & (ndvi > NDVI_THRESHOLD)
        built = valid & (ndbi > NDBI_THRESHOLD) & (ndvi <= NDVI_THRESHOLD)
        info = {
            "valid_oversampled_cells": total,
            "buffer_area_m2": float(buffer.area),
            "raster_crs": str(ds.crs),
            "raster_resolution_m": [abs(ds.transform.a), abs(ds.transform.e)],
            "scene_id": ds.tags().get("scene_id", "LC09_L2SP_144051_20240505_02_T1 (acquisition metadata)"),
        }
        return valid, vegetation, built, transform, out_shape, str(ds.crs), project, info


def landsat_fractions(raster_path: Path, lon: float, lat: float) -> tuple[float, float, dict[str, Any]]:
    valid, vegetation, built, _, _, _, _, info = landsat_grid(raster_path, lon, lat)
    total = int(valid.sum())
    return round(vegetation.sum() / total * 100, 2), round(built.sum() / total * 100, 2), info


def exclusive_partition(
    valid: np.ndarray,
    vegetation: np.ndarray,
    built: np.ndarray,
    transform: Affine,
    out_shape: tuple[int, int],
    raster_crs: str,
    project: Any,
    road_union: Any,
) -> tuple[float, float, float, float]:
    """Partition valid buffer area exclusively: roads -> vegetation -> built-up -> other."""
    if road_union is None or road_union.is_empty:
        road_mask = np.zeros(out_shape, dtype=bool)
    else:
        road_geom = road_union
        if raster_crs != CRS:
            from shapely.ops import transform as transform_geom

            road_geom = transform_geom(project.transform, road_union)
        road_mask = geometry_mask([mapping(road_geom)], out_shape=out_shape, transform=transform, invert=True)
    total = int(valid.sum())
    road_cells = valid & road_mask
    veg_excl = valid & ~road_cells & vegetation
    built_excl = valid & ~road_cells & ~veg_excl & built
    road_pct = round(road_cells.sum() / total * 100, 2)
    veg_pct = round(veg_excl.sum() / total * 100, 2)
    built_pct = round(built_excl.sum() / total * 100, 2)
    if road_pct + veg_pct + built_pct > 100.0:
        raise ValueError(f"Exclusive partition overflowed 100%: {road_pct} + {veg_pct} + {built_pct}")
    other_pct = round(max(0.0, 100.0 - road_pct - veg_pct - built_pct), 2)
    return veg_pct, built_pct, road_pct, other_pct


def fetch_osm_ways(lat: float, lon: float) -> tuple[list[dict[str, Any]], str]:
    query = f"[out:json][timeout:45];(way(around:650,{lat},{lon})[highway];);out geom;"
    last_exc: Exception | None = None
    for endpoint in OVERPASS_URLS:
        for attempt in range(3):
            request = urllib.request.Request(
                endpoint,
                data=urllib.parse.urlencode({"data": query}).encode("utf-8"),
                headers={"User-Agent": "urbanheat-map-station-proxies/1.0 (research project)"},
            )
            try:
                with urllib.request.urlopen(request, timeout=60) as response:
                    payload = json.load(response)
                return payload.get("elements", []), payload.get("osm3s", {}).get("timestamp_osm_base", "unknown")
            except (urllib.error.HTTPError, urllib.error.URLError) as exc:
                last_exc = exc
                code = getattr(exc, "code", None)
                if code in (429, 500, 502, 503, 504, None) and attempt < 2:
                    time.sleep(2 * (attempt + 1))
                    continue
                break
    assert last_exc is not None
    raise last_exc


def osm_metrics(lat: float, lon: float) -> tuple[float, float, str, int, Any]:
    to_utm = Transformer.from_crs("EPSG:4326", CRS, always_xy=True)
    x, y = to_utm.transform(lon, lat)
    buffer = Point(x, y).buffer(BUFFER_M, quad_segs=128)
    ways, timestamp = fetch_osm_ways(lat, lon)
    clipped: list[tuple[Any, str]] = []
    for way in ways:
        highway = way.get("tags", {}).get("highway")
        if highway not in ROW_HALF_WIDTH_M:
            continue
        coords = [(p["lon"], p["lat"]) for p in way.get("geometry", [])]
        if len(coords) < 2:
            continue
        line = LineString([to_utm.transform(*point) for point in coords]).intersection(buffer)
        if line.is_empty:
            continue
        pieces = list(line.geoms) if isinstance(line, MultiLineString) else [line]
        clipped.extend((piece, highway) for piece in pieces if isinstance(piece, LineString) and piece.length > 0)
    if not clipped:
        raise ValueError("OSM query returned no supported road centerlines inside buffer")
    road_union = unary_union([geom.buffer(ROW_HALF_WIDTH_M[hw], cap_style="flat") for geom, hw in clipped]).intersection(buffer)
    coverage = round(road_union.area / buffer.area * 100.0, 2)
    weighted_length = sum(geom.length * TRAFFIC_WEIGHTS[hw] for geom, hw in clipped)
    density = weighted_length / (buffer.area / 10000.0)
    traffic = round(min(100.0, density / MAX_WEIGHTED_DENSITY_M_PER_HA * 100.0), 2)
    return coverage, traffic, timestamp, len(clipped), road_union


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--raster", type=Path, default=DEFAULT_RASTER)
    parser.add_argument("--sites", type=Path, default=DEFAULT_SITES)
    parser.add_argument("--out", type=Path, default=DEFAULT_OUT)
    parser.add_argument("--landsat-only", action="store_true", help="write Landsat metrics with road fields blank")
    args = parser.parse_args()
    for path in (args.raster, args.sites):
        if not path.is_file():
            print(f"ERROR: required input does not exist: {path}", file=sys.stderr)
            return 2
    try:
        sites = read_sites(args.sites)
        if len(sites) != 3:
            raise ValueError(f"Expected the three specified station codes; found {[r.get('location_code') for r in sites]}")
        records = []
        osm_dates: set[str] = set()
        for station in sites:
            code = station["location_code"]
            lat, lon = float(station["latitude"]), float(station["longitude"])
            valid, vegetation, built, transform, out_shape, raster_crs, project, raster_info = landsat_grid(args.raster, lon, lat)
            total_cells = int(valid.sum())
            veg_raw = round(vegetation.sum() / total_cells * 100, 2)
            built_raw = round(built.sum() / total_cells * 100, 2)
            try:
                if args.landsat_only:
                    raise RuntimeError("OSM omitted by --landsat-only")
                road, traffic, osm_date, roads_used, road_union = osm_metrics(lat, lon)
                veg_excl, built_excl, road_excl, other_excl = exclusive_partition(
                    valid, vegetation, built, transform, out_shape, raster_crs, project, road_union
                )
                osm_dates.add(osm_date)
                road_status = "computed"
                partition_method = "exclusive_roads_then_veg_then_built_10x"
            except Exception as exc:
                if not args.landsat_only:
                    raise RuntimeError(f"OSM road metrics failed for {code}: {exc}") from exc
                road = traffic = ""
                veg_excl = built_excl = road_excl = other_excl = ""
                osm_date, roads_used = "", ""
                road_status = "not computed; OSM access unavailable or intentionally skipped"
                partition_method = "not computed"
            area_type, is_reference, area_note = AREA_TYPES[code]
            records.append({
                "location_code": code,
                "name": station["name"],
                "latitude": lat,
                "longitude": lon,
                "area_type": area_type,
                "is_reference": str(is_reference).lower(),
                "vegetation_pct": veg_raw,
                "built_up_pct": built_raw,
                "road_coverage_pct": road,
                "traffic_density": traffic,
                "locations_vegetation_pct": veg_excl,
                "locations_built_up_pct": built_excl,
                "locations_road_coverage_pct": road_excl,
                "locations_other_pct": other_excl,
                "locations_partition_method": partition_method,
                "traffic_proxy_type": "osm_road_network_capacity_proxy",
                "buffer_radius_m": int(BUFFER_M),
                "crs": CRS,
                "source_method": "proxy_500m_landsat_osm_v1",
                "landsat_scene_id": raster_info["scene_id"],
                "landsat_date": "2024-05-05",
                "landsat_raster": str(args.raster.relative_to(ROOT)) if args.raster.is_relative_to(ROOT) else str(args.raster),
                "ndvi_threshold": NDVI_THRESHOLD,
                "ndbi_threshold": NDBI_THRESHOLD,
                "oversample_factor": OVERSAMPLE,
                "valid_oversampled_cells": raster_info["valid_oversampled_cells"],
                "osm_snapshot": osm_date,
                "osm_road_segments": roads_used,
                "road_metric_status": road_status,
                "area_type_note": area_note,
                "is_estimated": "true",
            })
        args.out.parent.mkdir(parents=True, exist_ok=True)
        with args.out.open("w", newline="", encoding="utf-8") as stream:
            writer = csv.DictWriter(stream, fieldnames=list(records[0]))
            writer.writeheader()
            writer.writerows(records)
        print(f"Wrote {len(records)} proxy profiles to {args.out}")
        print(f"CRS={CRS}; radius={BUFFER_M:.0f} m; Landsat scene=LC09_L2SP_144051_20240505_02_T1")
        print(f"OSM snapshot(s): {', '.join(sorted(osm_dates)) if osm_dates else 'not acquired'}")
        for row in records:
            print(
                f"{row['location_code']}: raw(veg={row['vegetation_pct']}%, built_up={row['built_up_pct']}%, "
                f"road={row['road_coverage_pct'] or 'NOT COMPUTED'}%) "
                f"| exclusive_locations(veg={row['locations_vegetation_pct'] or 'NOT COMPUTED'}%, "
                f"built_up={row['locations_built_up_pct'] or 'NOT COMPUTED'}%, "
                f"road={row['locations_road_coverage_pct'] or 'NOT COMPUTED'}%, "
                f"other={row['locations_other_pct'] or 'NOT COMPUTED'}%) "
                f"| traffic_proxy={row['traffic_density'] or 'NOT COMPUTED'}"
            )
        return 0
    except Exception as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
