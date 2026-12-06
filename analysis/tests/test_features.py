import unittest
import numpy as np
from rasterio.transform import from_origin

from analysis.features import resample_average


class RasterAggregationTests(unittest.TestCase):
    def test_average_resampling_ignores_nodata_and_preserves_empty_cells(self):
        source = np.array([[1.0, 3.0], [5.0, np.nan]], dtype="float32")
        result = resample_average(
            source,
            from_origin(0, 20, 10, 10), "EPSG:32643",
            from_origin(0, 20, 20, 20), "EPSG:32643", 2, 1,
        )
        self.assertTrue(np.isclose(result[0, 0], 3.0))
        self.assertTrue(np.isnan(result[0, 1]))
