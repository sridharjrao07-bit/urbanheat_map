package com.uhims.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.uhims.service.BaselineResult;
import com.uhims.service.HeatCalculatorService;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class DashboardBaselineLabelTest {
  @Test
  void labelsBaselineAsPairedWhenUrbanUhiWasCalculated() {
    assertEquals(
        new DashboardView.BaselineMetricCopy(
            "PAIRED GREEN BASELINE", "mean of green readings paired to urban sites"),
        DashboardView.baselineMetricCopy(analysis(24.0, 1.2)));
  }

  @Test
  void labelsReferenceOnlyMeanAsContextWhenThereAreNoUrbanPairs() {
    assertEquals(
        new DashboardView.BaselineMetricCopy(
            "GREEN REFERENCE MEAN", "reference context; no urban readings to pair"),
        DashboardView.baselineMetricCopy(analysis(24.0, null)));
  }

  private HeatCalculatorService.Analysis analysis(Double baseline, Double meanUhi) {
    return new HeatCalculatorService.Analysis(
        LocalDate.of(2026, 12, 8),
        List.of(),
        baseline,
        new BaselineResult.Observed("test baseline"),
        0,
        0,
        null,
        meanUhi,
        null,
        List.of(),
        List.of());
  }
}
