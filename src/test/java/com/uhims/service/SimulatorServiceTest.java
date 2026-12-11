package com.uhims.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.uhims.model.Location;
import org.junit.jupiter.api.Test;

class SimulatorServiceTest {
  private Location loc() {
    return new Location(
        1, "LOC-TEST", "Test Site", 12.97, 77.59, "Commercial", false, 20, 50, 15, 60);
  }

  @Test
  void simulateProducesBaselineAndScenarioScores() {
    var result = new SimulatorService().simulate(loc(), 4.0, 25.0, 30.0, 20.0, 70.0);
    assertTrue(result.baselineScore() >= 0 && result.baselineScore() <= 100);
    assertTrue(result.scenarioScore() >= 0 && result.scenarioScore() <= 100);
    assertEquals(
        Math.round(result.scenarioScore()) - Math.round(result.baselineScore()), result.change());
    assertNotNull(result.baselineTier());
    assertNotNull(result.scenarioTier());
    // Scenario with more vegetation (all other scenario factors equal) scores lower.
    var moreVeg = new SimulatorService().simulate(loc(), 4.0, 30.0, 0.0, 0.0, 70.0);
    var baselineOnly = new SimulatorService().simulate(loc(), 4.0, 25.0, 0.0, 0.0, 70.0);
    assertTrue(moreVeg.scenarioScore() < baselineOnly.scenarioScore());
  }

  @Test
  void rejectsNaNInputs() {
    assertThrows(
        IllegalArgumentException.class,
        () -> new SimulatorService().simulate(loc(), Double.NaN, 25.0, 30.0, 20.0, 70.0));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new SimulatorService()
                .simulate(loc(), 4.0, Double.POSITIVE_INFINITY, 30.0, 20.0, 70.0));
    assertThrows(
        IllegalArgumentException.class,
        () -> new SimulatorService().simulate(loc(), 4.0, 25.0, Double.NaN, 20.0, 70.0));
  }

  @Test
  void rejectsOutOfRangeScenarioInputs() {
    assertThrows(
        IllegalArgumentException.class,
        () -> new SimulatorService().simulate(loc(), 4.0, 25.0, 101.0, 20.0, 70.0));
    assertThrows(
        IllegalArgumentException.class,
        () -> new SimulatorService().simulate(loc(), 4.0, 25.0, -1.0, 20.0, 70.0));
  }

  @Test
  void doesNotMutatePersistedLocation() {
    Location loc = loc();
    double beforeVeg = loc.vegetation();
    double beforeBuilt = loc.builtUp();
    new SimulatorService().simulate(loc, 4.0, 25.0, 30.0, 20.0, 70.0);
    assertEquals(beforeVeg, loc.vegetation());
    assertEquals(beforeBuilt, loc.builtUp());
  }
}
