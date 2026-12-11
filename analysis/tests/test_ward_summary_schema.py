"""Validate the city-scale ward summary GeoJSON schema and provenance fields.

Run from the repository root:
    python -m pytest analysis/tests/test_ward_summary_schema.py

Only the Python standard library is used so the check runs without GeoPandas
or rasterio. It validates the *produced* asset, not the pipeline that builds it.
"""

from __future__ import annotations

import json
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[2]
WARD_STATS = REPO_ROOT / "outputs" / "real" / "bengaluru_ward_lst_stats.geojson"

SCENE_ID = "LC09_L2SP_144051_20240505_02_T1"
EXPECTED_WARDS = 243
SUPPORT_M = 100.0

REQUIRED_PROPERTIES = [
    "KGISWardName",
    "KGISWardNo",
    "satellite_mean_lst_c",
    "modeled_mean_lst_c",
    "satellite_pixel_count",
    "modeled_pixel_count",
]

REQUIRED_METADATA = ["scene_id", "date", "support_m", "disclaimer"]


def _load() -> dict | None:
    if not WARD_STATS.is_file():
        return None
    return json.loads(WARD_STATS.read_text(encoding="utf-8"))


def test_ward_stats_file_exists() -> None:
    assert WARD_STATS.is_file(), f"missing ward summary asset: {WARD_STATS}"


def test_ward_summary_schema_and_provenance() -> None:
    data = _load()
    assert data is not None, "ward summary asset must be generated first"
    assert data.get("type") == "FeatureCollection"

    features = data.get("features", [])
    assert len(features) == EXPECTED_WARDS, (
        f"expected {EXPECTED_WARDS} ward summaries, found {len(features)}"
    )

    for feature in features:
        assert feature.get("type") == "Feature"
        assert feature.get("geometry") is not None
        props = feature.get("properties", {}) or {}
        for key in REQUIRED_PROPERTIES:
            assert key in props, f"ward property missing: {key}"
        # LST values are surface temperature, never air-temperature RMSE.
        assert "rmse" not in props, "satellite LST vs air-temperature RMSE must not be stored"

    metadata = data.get("metadata", {}) or {}
    for key in REQUIRED_METADATA:
        assert key in metadata, f"ward metadata missing: {key}"
    assert metadata["scene_id"] == SCENE_ID
    assert metadata["date"] == "2024-05-05"
    assert metadata["support_m"] == SUPPORT_M
    disclaimer = str(metadata.get("disclaimer", ""))
    assert "not field measurements" in disclaimer
    assert "rmse" not in disclaimer.lower()
