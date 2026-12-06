import unittest
import pandas as pd

from analysis.spatial_cv import iter_spatial_splits, spatial_block_groups


class SpatialCvTests(unittest.TestCase):
    def test_spatial_folds_never_split_a_block(self):
        x = pd.DataFrame({"x": range(12)})
        y = pd.Series(range(12))
        groups = pd.Series([f"block-{i // 2}" for i in range(12)])
        folds = list(iter_spatial_splits(x, y, groups, 3))
        self.assertEqual(len(folds), 3)
        for train, test in folds:
            self.assertTrue(set(groups.iloc[train]).isdisjoint(set(groups.iloc[test])))

    def test_block_assignment_uses_projected_5km_cells(self):
        x = pd.Series([0.0, 4999.0, 5000.0])
        y = pd.Series([0.0, 4999.0, 0.0])
        groups = spatial_block_groups(x, y, 5000)
        self.assertEqual(groups.iloc[0], groups.iloc[1])
        self.assertNotEqual(groups.iloc[0], groups.iloc[2])
