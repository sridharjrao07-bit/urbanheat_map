package com.uhims.service;

import com.uhims.model.Location;
import com.uhims.model.SimulationResult;

public class SimulatorService {
  public SimulationResult simulate(
      Location location,
      double observedUhi,
      double vegetation,
      double pavementAdoption,
      double builtMitigation,
      double traffic) {
    for (double input :
        new double[] {
          observedUhi,
          vegetation,
          pavementAdoption,
          builtMitigation,
          traffic,
          location.vegetation(),
          location.builtUp(),
          location.roadCoverage(),
          location.traffic()
        })
      if (!Double.isFinite(input))
        throw new IllegalArgumentException("Scenario inputs must be finite numbers");
    double maxVegetation = location.vegetation() + Math.max(0, location.remainingLand());
    if (vegetation < location.vegetation() - 1e-9 || vegetation > maxVegetation + 1e-9)
      throw new IllegalArgumentException("Vegetation increase must use available open land/water");
    for (double input : new double[] {pavementAdoption, builtMitigation, traffic})
      if (input < 0 || input > 100)
        throw new IllegalArgumentException("Scenario inputs must be 0–100");
    double baselineScore = HeatCalculatorService.priority(observedUhi, location);
    var weights = HeatCalculatorService.priorityWeights();
    double scenario =
        HeatCalculatorService.priority(
            observedUhi,
            vegetation,
            location.builtUp() * (1 - builtMitigation / 100),
            location.roadCoverage() * (1 - pavementAdoption / 100),
            traffic,
            weights);
    int roundedBaseline = (int) Math.round(baselineScore);
    int roundedScenario = (int) Math.round(scenario);
    return new SimulationResult(
        baselineScore,
        scenario,
        roundedScenario - roundedBaseline,
        HeatCalculatorService.tier(roundedBaseline),
        HeatCalculatorService.tier(roundedScenario));
  }
}
