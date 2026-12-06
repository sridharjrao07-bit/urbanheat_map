"""Spatial-block cross-validation helpers used by the Landsat training run."""
from __future__ import annotations

import numpy as np
import pandas as pd
from sklearn.model_selection import GroupKFold


def spatial_block_groups(x_m: pd.Series, y_m: pd.Series, block_m: int) -> pd.Series:
    if block_m <= 0:
        raise ValueError("Spatial block size must be positive")
    return (np.floor(x_m / block_m).astype("int64").astype(str) + "_" +
            np.floor(y_m / block_m).astype("int64").astype(str))


def iter_spatial_splits(x: pd.DataFrame, y: pd.Series, groups: pd.Series, n_splits: int):
    if n_splits < 2 or groups.nunique() < n_splits:
        raise ValueError("Need at least two distinct spatial blocks per requested fold")
    for train_idx, test_idx in GroupKFold(n_splits=n_splits).split(x, y, groups):
        if set(groups.iloc[train_idx]).intersection(set(groups.iloc[test_idx])):
            raise RuntimeError("Spatial leakage: a block appears in both train and validation folds")
        yield train_idx, test_idx
