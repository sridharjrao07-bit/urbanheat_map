#!/usr/bin/env python3
"""Validate and prepare the supplied BBMP ward boundary without changing it."""
from __future__ import annotations

import json
from pathlib import Path

import geopandas as gpd
from shapely import make_valid
from shapely.ops import unary_union
from shapely.validation import explain_validity


ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "data/boundary/BBMP.geojson"
OUT = ROOT / "data/boundary"
TARGET_CRS = "EPSG:32643"


def main() -> None:
    # Parse JSON first; reject truncation or a malformed/non-243 ward file.
    with SOURCE.open(encoding="utf-8") as stream:
        raw = json.load(stream)
    features = raw.get("features", [])
    if raw.get("type") != "FeatureCollection" or len(features) != 243:
        raise SystemExit(f"Expected a 243-feature GeoJSON FeatureCollection; found {len(features)}")

    wards_source = gpd.read_file(SOURCE)
    if wards_source.crs is None:
        raise SystemExit("Source boundary has no CRS; will not guess or reproject it")
    invalid_rows = []
    for ix, row in wards_source.iterrows():
        geom = row.geometry
        if geom is None or geom.is_empty or not geom.is_valid:
            invalid_rows.append({
                "feature_index": int(ix),
                "ward_no": str(row.get("KGISWardNo", "")),
                "ward_name": str(row.get("KGISWardName", "")),
                "reason": "missing or empty geometry" if geom is None or geom.is_empty else explain_validity(geom),
            })

    wards_4326 = wards_source.to_crs("EPSG:4326")
    area_4326_deg2 = float(wards_4326.geometry.area.sum())
    wards_utm = wards_source.to_crs(TARGET_CRS)
    original_area_m2 = float(wards_utm.geometry.area.sum())

    # The raw union fails on this source because invalid holes cannot be
    # assigned to shells. make_valid is therefore required before dissolve.
    wards_repaired = wards_utm.copy()
    wards_repaired.geometry = wards_repaired.geometry.map(make_valid)
    if not wards_repaired.geometry.is_valid.all():
        raise SystemExit("make_valid did not produce valid ward geometries")
    repaired_area_m2 = float(wards_repaired.geometry.area.sum())
    ward_repair_change_pct = (repaired_area_m2 / original_area_m2 - 1.0) * 100.0

    # Dissolve the repaired wards. Then validate/repair the dissolved geometry
    # as requested, recording the actual operation in the JSON report.
    dissolved_geom = unary_union(wards_repaired.geometry.tolist())
    post_dissolve_repair = "not needed; dissolved geometry valid"
    if not dissolved_geom.is_valid:
        dissolved_geom = make_valid(dissolved_geom)
        post_dissolve_repair = "shapely.make_valid after dissolve"
    if dissolved_geom.geom_type not in {"Polygon", "MultiPolygon"} or not dissolved_geom.is_valid:
        raise SystemExit(f"Dissolved boundary is not a valid polygonal geometry: {dissolved_geom.geom_type}")

    dissolved_area_m2 = float(dissolved_geom.area)
    dissolved_change_pct = (dissolved_area_m2 / original_area_m2 - 1.0) * 100.0
    OUT.mkdir(parents=True, exist_ok=True)
    wards_repaired.to_file(OUT / "bengaluru_wards_repaired.geojson", driver="GeoJSON")
    city = gpd.GeoDataFrame(
        [{"name": "BBMP 2022 dissolved candidate", "source_feature_count": 243,
          "repair_method": "shapely.make_valid per ward before dissolve; " + post_dissolve_repair}],
        geometry=[dissolved_geom], crs=TARGET_CRS,
    )
    city.to_file(OUT / "bengaluru_city_dissolved.geojson", driver="GeoJSON")

    report = {
        "source": "data/boundary/BBMP.geojson (preserved unchanged)",
        "source_json_valid": True,
        "source_feature_count": len(features),
        "source_crs": wards_source.crs.to_string(),
        "source_geometry_types": sorted(wards_source.geom_type.unique().tolist()),
        "invalid_geometry_count": len(invalid_rows),
        "invalid_geometries": invalid_rows,
        "area_epsg4326_sum": {"value": area_4326_deg2, "units": "square degrees (not an equal-area measure)"},
        "area_epsg32643_original_sum": {"value": original_area_m2, "units": "m^2; summed ward areas, overlaps counted"},
        "ward_repair": {
            "method": "shapely.make_valid applied to each ward before dissolve; raw union failed on invalid input",
            "feature_count": len(wards_repaired),
            "all_valid": bool(wards_repaired.geometry.is_valid.all()),
            "area_sum_m2": repaired_area_m2,
            "area_change_pct_vs_original_sum": ward_repair_change_pct,
        },
        "dissolved_city": {
            "feature_count": 1,
            "geometry_type": dissolved_geom.geom_type,
            "valid": bool(dissolved_geom.is_valid),
            "crs": TARGET_CRS,
            "post_dissolve_repair": post_dissolve_repair,
            "area_m2": dissolved_area_m2,
            "area_change_pct_vs_original_summed_wards": dissolved_change_pct,
            "note": "Dissolved city area excludes overlapping ward areas; its change vs summed original wards includes both repair and removal of overlaps.",
        },
        "outputs": [
            "data/boundary/bengaluru_city_dissolved.geojson",
            "data/boundary/bengaluru_wards_repaired.geojson",
            "data/boundary/boundary_report.json",
            "data/boundary/boundary_report.md",
        ],
    }
    (OUT / "boundary_report.json").write_text(json.dumps(report, indent=2), encoding="utf-8")
    summary = (
        f"The supplied {len(features)}-ward BBMP GeoJSON parsed successfully. "
        f"{len(invalid_rows)} source geometries were invalid. Each ward was repaired with Shapely `make_valid` "
        f"before dissolve; the repaired summed area changed {ward_repair_change_pct:.2f}% from the original "
        f"summed ward area. The wards were dissolved in EPSG:32643 to one valid {dissolved_geom.geom_type} "
        f"of {dissolved_area_m2 / 1e6:.2f} km². The original source file was not modified."
    )
    (OUT / "boundary_report.md").write_text(summary + "\n", encoding="utf-8")
    print(json.dumps(report, indent=2))


if __name__ == "__main__":
    main()
