import unittest

from analysis.train_city_lst import format_acquisition_banner, format_metric_summary


class DemoMetricFormattingTests(unittest.TestCase):
    def test_summary_uses_values_from_metrics_payload(self):
        summary = format_metric_summary({
            "spatial_holdout_R2": 0.3014,
            "spatial_holdout_RMSE_C": 1.2345,
            "NDVI_only_linear_baseline_R2": 0.0712,
            "NDVI_only_linear_baseline_RMSE_C": 1.9876,
            "city_mean_baseline_R2": -0.25,
            "city_mean_baseline_RMSE_C": 2.5,
        }, "Fixture")
        self.assertIn("RF spatial-holdout R² 0.301 / RMSE 1.234 °C", summary)
        self.assertIn("NDVI-only R² 0.071 / RMSE 1.988 °C", summary)
        self.assertIn("city-mean R² -0.250 / RMSE 2.500 °C", summary)

    def test_acquisition_banner_handles_missing_metadata_fields(self):
        banner = format_acquisition_banner({
            "dataset_type": "real_landsat_scene",
            "acquisition": {"scene_id": "scene-123"},
        })
        self.assertIn("scene-123", banner)
        self.assertIn("date unavailable", banner)
        self.assertIn("cloud cover unavailable", banner)
        self.assertIn("incomplete supplied acquisition metadata", banner)

    def test_synthetic_banner_never_claims_real_scene(self):
        banner = format_acquisition_banner({"dataset_type": "synthetic_smoke_test"})
        self.assertIn("SYNTHETIC SMOKE-TEST RUN", banner)
        self.assertIn("NOT BENGALURU RESULTS", banner)


if __name__ == "__main__":
    unittest.main()
