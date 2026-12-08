import unittest

import numpy as np

from analysis.landsat_common import (
    QA_PIXEL_BITS,
    calculate_built_intensity,
    calculate_indices,
    liang_albedo,
    qa_pixel_invalid_mask,
    scale_landsat_lst_c,
    scale_st_qa_k,
    scale_surface_reflectance,
)


class LandsatCommonTests(unittest.TestCase):
    def test_surface_reflectance_scale_and_offset(self):
        actual = scale_surface_reflectance(np.array([0, 10000], dtype=np.uint16))
        np.testing.assert_allclose(actual, [-0.2, 0.075], rtol=0, atol=1e-7)

    def test_st_b10_scale_to_celsius_without_emissivity_adjustment(self):
        actual = scale_landsat_lst_c(np.array([0, 30000], dtype=np.uint16))
        np.testing.assert_allclose(actual, [-124.15, -21.6094], rtol=0, atol=1e-4)

    def test_st_qa_scale_to_kelvin_uncertainty(self):
        actual = scale_st_qa_k(np.array([0, 123], dtype=np.uint16))
        np.testing.assert_allclose(actual, [0.0, 1.23], rtol=0, atol=1e-7)

    def test_qa_mask_rejects_each_documented_bit_and_nonfinite_values(self):
        self.assertEqual(
            QA_PIXEL_BITS,
            {
                "fill": 0,
                "dilated_cloud": 1,
                "cirrus": 2,
                "cloud": 3,
                "cloud_shadow": 4,
                "snow": 5,
            },
        )
        qa = np.array([0, *(1 << bit for bit in range(6)), np.nan])
        np.testing.assert_array_equal(
            qa_pixel_invalid_mask(qa), [False, True, True, True, True, True, True, True]
        )

    def test_indices_use_expected_band_pairs_and_mask_zero_denominators(self):
        indices = calculate_indices(
            red=np.array([0.2, 0.0]),
            green=np.array([0.4, 0.0]),
            nir=np.array([0.6, 0.0]),
            swir1=np.array([0.8, 0.0]),
        )
        np.testing.assert_allclose(indices["NDVI"][0], 0.5, atol=1e-7)
        np.testing.assert_allclose(indices["NDBI"][0], 1.0 / 7.0, atol=1e-7)
        np.testing.assert_allclose(indices["NDWI"][0], -0.2, atol=1e-7)
        self.assertTrue(all(np.isnan(indices[name][1]) for name in ("NDVI", "NDBI", "NDWI")))

    def test_liang_albedo_coefficients(self):
        actual = liang_albedo(
            blue=np.array([0.1]),
            red=np.array([0.2]),
            nir=np.array([0.3]),
            swir1=np.array([0.4]),
            swir2=np.array([0.5]),
        )
        np.testing.assert_allclose(actual, [0.2417], rtol=0, atol=1e-7)

    def test_built_intensity_is_ndbi_minus_ndvi(self):
        actual = calculate_built_intensity(np.array([0.3, -0.2]), np.array([0.5, 0.1]))
        np.testing.assert_allclose(actual, [-0.2, -0.3], rtol=0, atol=1e-7)


if __name__ == "__main__":
    unittest.main()
