import unittest
import tempfile
from pathlib import Path

import pandas as pd
import numpy as np
import rasterio
from pyproj import Transformer
from rasterio.transform import from_origin

from analysis.features import prepare_training_support, resample_average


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

    def test_minimum_valid_coverage_discards_single_valid_subpixel(self):
        source = np.array([[42.0, np.nan], [np.nan, np.nan]], dtype="float32")
        result = resample_average(
            source,
            from_origin(0, 20, 10, 10), "EPSG:32643",
            from_origin(0, 20, 20, 20), "EPSG:32643", 1, 1,
        )
        self.assertTrue(np.isnan(result[0, 0]))

    def test_minimum_valid_coverage_retains_cells_at_or_above_threshold(self):
        source = np.array([[2.0, 4.0], [6.0, np.nan]], dtype="float32")
        result = resample_average(
            source,
            from_origin(0, 20, 10, 10), "EPSG:32643",
            from_origin(0, 20, 20, 20), "EPSG:32643", 1, 1,
        )
        self.assertTrue(np.isclose(result[0, 0], 4.0))

    def test_prepare_training_support_applies_default_coverage_to_predictors_and_lst(self):
        with tempfile.TemporaryDirectory() as temp_dir:
            root = Path(temp_dir)
            transform = from_origin(766000, 1430040, 10, 10)
            valid = np.zeros((4, 4), dtype=bool)
            valid[0, 0] = True  # one of four source pixels in the first output cell
            valid[0:2, 2:4] = True
            valid[2:4, 2:4] = True
            names = ["NDVI", "NDBI", "NDWI", "albedo", "built_intensity"]
            values = [0.2, 0.1, 0.1, 0.3, -0.1]
            predictors_path = root / "predictors.tif"
            with rasterio.open(
                predictors_path,
                "w",
                driver="GTiff",
                width=4,
                height=4,
                count=len(names),
                dtype="float32",
                nodata=-9999.0,
                crs="EPSG:32643",
                transform=transform,
            ) as dataset:
                for index, (name, value) in enumerate(zip(names, values), 1):
                    band = np.where(valid, value, -9999.0).astype("float32")
                    dataset.write(band, index)
                    dataset.set_band_description(index, name)

            lst_path = root / "lst.tif"
            with rasterio.open(
                lst_path,
                "w",
                driver="GTiff",
                width=4,
                height=4,
                count=1,
                dtype="float32",
                nodata=-9999.0,
                crs="EPSG:32643",
                transform=transform,
            ) as dataset:
                dataset.write(np.where(valid, 30.0, -9999.0).astype("float32"), 1)

            pixels_path = root / "pixels.csv"
            pd.DataFrame({"sample_data_type": ["unit_fixture"]}).to_csv(pixels_path, index=False)
            sites_path = root / "sites.csv"
            lon, lat = Transformer.from_crs("EPSG:32643", "EPSG:4326", always_xy=True).transform(766005, 1430035)
            pd.DataFrame({"site_id": ["fixture"], "longitude": [lon], "latitude": [lat]}).to_csv(
                sites_path, index=False
            )
            output_dir = root / "out"
            output_dir.mkdir()

            prepared = prepare_training_support(
                pixels_path, predictors_path, lst_path, sites_path, output_dir,
                target_support_m=20.0,
            )

            with rasterio.open(prepared.rasters_path) as dataset:
                predictors = dataset.read(1)
                self.assertEqual(predictors[0, 0], -9999.0)
                self.assertTrue(np.isclose(predictors[0, 1], values[0]))
                self.assertEqual(dataset.tags()["min_valid_coverage"], "0.700")
            with rasterio.open(prepared.lst_path) as dataset:
                lst = dataset.read(1)
                self.assertEqual(lst[0, 0], -9999.0)
                self.assertEqual(lst[0, 1], 30.0)
