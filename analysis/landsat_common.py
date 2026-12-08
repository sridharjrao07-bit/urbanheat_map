"""Shared scaling, QA masking, and spectral calculations for Landsat C2 L2."""
from __future__ import annotations

import numpy as np
import geopandas as gpd

SR_SCALE = 0.0000275
SR_OFFSET = -0.2
ST_B10_SCALE = 0.00341802
ST_B10_OFFSET_K = 149.0
KELVIN_TO_CELSIUS = -273.15
ST_QA_SCALE = 0.01
INDEX_DENOMINATOR_EPSILON = 1e-8

QA_PIXEL_BITS = {
    "fill": 0,
    "dilated_cloud": 1,
    "cirrus": 2,
    "cloud": 3,
    "cloud_shadow": 4,
    "snow": 5,
}
QA_PIXEL_REJECT_MASK = sum(1 << bit for bit in QA_PIXEL_BITS.values())


def project_boundary_geometry(geometry, boundary_crs, target_crs):
    """Project one boundary geometry using the CRS declared by its source file."""
    if boundary_crs is None:
        raise ValueError("Boundary file must declare a CRS")
    return gpd.GeoSeries([geometry], crs=boundary_crs).to_crs(target_crs).iloc[0]


def scale_surface_reflectance(dn: np.ndarray) -> np.ndarray:
    """Scale Landsat C2 L2 SR DN to reflectance without clipping values."""
    return np.asarray(dn, dtype=np.float32) * SR_SCALE + SR_OFFSET


def scale_landsat_lst_c(dn: np.ndarray) -> np.ndarray:
    """Scale ST_B10 DN to Celsius; the L2 product needs no extra emissivity correction."""
    kelvin = np.asarray(dn, dtype=np.float32) * ST_B10_SCALE + ST_B10_OFFSET_K
    return kelvin + KELVIN_TO_CELSIUS


def scale_st_qa_k(dn: np.ndarray) -> np.ndarray:
    """Scale ST_QA DN to its uncertainty in Kelvin."""
    return np.asarray(dn, dtype=np.float32) * ST_QA_SCALE


def qa_pixel_invalid_mask(qa_pixel: np.ndarray) -> np.ndarray:
    """Return True for non-finite QA or any QA_PIXEL bit 0 through 5."""
    qa = np.asarray(qa_pixel)
    finite = np.isfinite(qa)
    safe_qa = np.where(finite, qa, 0).astype(np.uint16)
    return ~finite | ((safe_qa & QA_PIXEL_REJECT_MASK) != 0)


def _normalized_difference(a: np.ndarray, b: np.ndarray) -> np.ndarray:
    a_values, b_values = np.broadcast_arrays(
        np.asarray(a, dtype=np.float32), np.asarray(b, dtype=np.float32)
    )
    denominator = a_values + b_values
    return np.divide(
        a_values - b_values,
        denominator,
        out=np.full(denominator.shape, np.nan, dtype=np.float32),
        where=np.isfinite(denominator)
        & (np.abs(denominator) > INDEX_DENOMINATOR_EPSILON),
    )


def calculate_indices(
    *, red: np.ndarray, green: np.ndarray, nir: np.ndarray, swir1: np.ndarray
) -> dict[str, np.ndarray]:
    """Calculate NDVI, NDBI, and NDWI from scaled surface reflectance."""
    return {
        "NDVI": _normalized_difference(nir, red),
        "NDBI": _normalized_difference(swir1, nir),
        "NDWI": _normalized_difference(green, nir),
    }


def liang_albedo(
    *,
    blue: np.ndarray,
    red: np.ndarray,
    nir: np.ndarray,
    swir1: np.ndarray,
    swir2: np.ndarray,
) -> np.ndarray:
    """Estimate broadband albedo with the specified Liang OLI coefficients."""
    blue, red, nir, swir1, swir2 = np.broadcast_arrays(
        *(
            np.asarray(value, dtype=np.float32)
            for value in (blue, red, nir, swir1, swir2)
        )
    )
    return (
        0.356 * blue
        + 0.130 * red
        + 0.373 * nir
        + 0.085 * swir1
        + 0.072 * swir2
        - 0.0018
    ).astype(np.float32)


def calculate_built_intensity(ndbi: np.ndarray, ndvi: np.ndarray) -> np.ndarray:
    """Calculate built intensity as NDBI minus NDVI."""
    ndbi_values, ndvi_values = np.broadcast_arrays(
        np.asarray(ndbi, dtype=np.float32), np.asarray(ndvi, dtype=np.float32)
    )
    return ndbi_values - ndvi_values
