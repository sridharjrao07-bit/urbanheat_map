package com.uhims.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.uhims.model.HeatAnalysisResult;
import com.uhims.model.Location;
import java.util.List;
import org.junit.jupiter.api.Test;

class PrioritySensitivityServiceTest {
  @Test
  void configuredWeightsSumToOneAndSensitivityRanksStayValid() {
    var weights = HeatCalculatorService.priorityWeights();
    assertEquals(1.0, weights.sum(), 1e-9);
    Location parkEdge = location(1, "Park Edge", 25, 40, 10, 35);
    Location market = location(2, "Market", 12, 65, 20, 80);
    Location industrial = location(3, "Industrial", 8, 70, 15, 72);
    List<HeatAnalysisResult> sites =
        List.of(result(parkEdge, 1.0), result(market, 4.0), result(industrial, 3.0));

    var ranges = new PrioritySensitivityService().analyze(sites);
    assertEquals(3, ranges.size());
    assertEquals(
        List.of(1, 2, 3),
        ranges.stream().map(PrioritySensitivityService.RankRange::baseRank).toList());
    assertTrue(ranges.stream().allMatch(range -> range.bestRank() <= range.baseRank()));
    assertTrue(ranges.stream().allMatch(range -> range.worstRank() >= range.baseRank()));
  }

  @Test
  void duplicateSiteNamesKeepDistinctSensitivityRanksById() {
    Location first = location(7, "Main Road", 10, 60, 20, 80);
    Location second = location(8, "Main Road", 30, 40, 10, 50);
    var ranges =
        new PrioritySensitivityService().analyze(List.of(result(first, 4.0), result(second, 2.0)));
    assertEquals(
        List.of(7L, 8L),
        ranges.stream().map(PrioritySensitivityService.RankRange::locationId).toList());
    assertEquals(
        List.of(1, 2),
        ranges.stream().map(PrioritySensitivityService.RankRange::baseRank).toList());
  }

  private HeatAnalysisResult result(Location location, double uhi) {
    return new HeatAnalysisResult(
        location,
        25.0 + uhi,
        uhi,
        HeatCalculatorService.priority(uhi, location),
        0,
        "Moderate Improvements",
        HeatCalculatorService.zone(uhi));
  }

  private Location location(
      long id, String name, double vegetation, double built, double road, double traffic) {
    return new Location(
        id, "L" + id, name, 12, 77, "Residential", false, vegetation, built, road, traffic);
  }
}
