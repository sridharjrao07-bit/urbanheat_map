import tempfile
import unittest
from pathlib import Path

import geopandas as gpd
from shapely.geometry import box

from analysis.landsat_common import project_boundary_geometry


class BoundaryCrsTests(unittest.TestCase):
    def test_projects_boundary_files_using_their_declared_crs(self):
        target_crs = "EPSG:32643"
        geographic = box(77.58, 12.96, 77.59, 12.97)
        projected = gpd.GeoSeries([geographic], crs="EPSG:4326").to_crs(target_crs).iloc[0]

        with tempfile.TemporaryDirectory() as temp_dir:
            for source_crs, geometry, filename in (
                ("EPSG:4326", geographic, "boundary_4326.gpkg"),
                (target_crs, projected, "boundary_32643.gpkg"),
            ):
                path = Path(temp_dir) / filename
                gpd.GeoDataFrame({"name": [filename]}, geometry=[geometry], crs=source_crs).to_file(
                    path, driver="GPKG"
                )
                boundary = gpd.read_file(path)
                actual = project_boundary_geometry(
                    boundary.geometry.iloc[0], boundary.crs, target_crs
                )
                self.assertTrue(actual.equals_exact(projected, 1e-5), filename)

    def test_rejects_boundary_with_undefined_crs(self):
        with self.assertRaisesRegex(ValueError, "CRS"):
            project_boundary_geometry(box(77.58, 12.96, 77.59, 12.97), None, "EPSG:32643")


if __name__ == "__main__":
    unittest.main()
