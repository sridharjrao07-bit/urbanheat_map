import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import numpy as np
import pandas as pd
import rasterio
from rasterio.transform import from_origin

from analysis.train_city_lst import main, validate_training_inputs


class TrainCityValidationTests(unittest.TestCase):
    def setUp(self):
        self.temp_dir = tempfile.TemporaryDirectory()
        self.root = Path(self.temp_dir.name)
        self.pixels = self.root / "pixels.csv"
        self.predictors = self.root / "predictors.tif"
        self.lst = self.root / "lst.tif"
        self.sites = self.root / "sites.csv"
        self.sensor = self.root / "sensor.csv"
        self.write_rasters()
        self.write_csvs()

    def tearDown(self):
        self.temp_dir.cleanup()

    def write_rasters(self, *, lst_transform=None):
        transform = from_origin(500000, 1500000, 30, 30)
        values = [0.2, 0.1, 0.0, 0.3, 0.1]
        names = ["NDVI", "NDBI", "NDWI", "albedo", "built_intensity"]
        with rasterio.open(
            self.predictors,
            "w",
            driver="GTiff",
            width=2,
            height=2,
            count=len(names),
            dtype="float32",
            crs="EPSG:32643",
            transform=transform,
            nodata=-9999.0,
        ) as dataset:
            for index, (name, value) in enumerate(zip(names, values), 1):
                dataset.write(np.full((2, 2), value, dtype="float32"), index)
                dataset.set_band_description(index, name)
        with rasterio.open(
            self.lst,
            "w",
            driver="GTiff",
            width=2,
            height=2,
            count=1,
            dtype="float32",
            crs="EPSG:32643",
            transform=lst_transform or transform,
            nodata=-9999.0,
        ) as dataset:
            dataset.write(np.full((2, 2), 30.0, dtype="float32"), 1)

    def write_csvs(self):
        rows = 100
        pd.DataFrame({
            "row": np.zeros(rows, dtype=int),
            "col": np.zeros(rows, dtype=int),
            "lst_c": np.full(rows, 30.0),
            "NDVI": np.full(rows, 0.2),
            "NDBI": np.full(rows, 0.1),
            "NDWI": np.zeros(rows),
            "albedo": np.full(rows, 0.3),
            "built_intensity": np.full(rows, -0.1),
        }).to_csv(self.pixels, index=False)
        pd.DataFrame({
            "site_id": ["site-1"], "longitude": [77.59], "latitude": [12.97],
            "LST_C": [30.0],
        }).to_csv(self.sites, index=False)
        pd.DataFrame({
            "site_id": ["EXAMPLE-1", "EXAMPLE-2"],
            "measured_uhi_c": [np.nan, np.nan],
            "is_example": [True, True],
        }).to_csv(self.sensor, index=False)

    def validate(self, sensor_path=None):
        return validate_training_inputs(
            self.pixels, self.predictors, self.lst, self.sites,
            sensor_path or self.sensor, training_support_m=100.0,
        )

    def test_mixed_example_and_real_sensor_rows_fail_before_output_creation(self):
        sensor = pd.DataFrame({
            "site_id": ["site-1", "EXAMPLE-1"],
            "measured_uhi_c": [1.2, np.nan],
            "is_example": [False, True],
        })
        sensor.to_csv(self.sensor, index=False)
        output = self.root / "must_not_exist"
        with patch.object(sys, "argv", [
            "train_city_lst.py", "--pixels", str(self.pixels),
            "--rasters", str(self.predictors), "--lst-raster", str(self.lst),
            "--sites", str(self.sites), "--sensor", str(self.sensor),
            "--out", str(output),
        ]):
            with self.assertRaisesRegex(ValueError, "example rows"):
                main()
        self.assertFalse(output.exists())

    def test_predictor_and_lst_grid_transform_must_match(self):
        shifted = from_origin(500001, 1500000, 30, 30)
        self.write_rasters(lst_transform=shifted)
        with self.assertRaisesRegex(ValueError, "same grid and transform"):
            self.validate()

    def test_required_pixel_columns_are_checked(self):
        pixels = pd.read_csv(self.pixels).drop(columns=["NDBI"])
        pixels.to_csv(self.pixels, index=False)
        with self.assertRaisesRegex(ValueError, "NDBI"):
            self.validate()


if __name__ == "__main__":
    unittest.main()
