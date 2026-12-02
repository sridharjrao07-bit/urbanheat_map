package com.uhims.service;

import com.uhims.model.*;

public class SimulatorService {
  public SimulationResult simulate(
      Location l,
      double observedUhi,
      double vegetation,
      double pavementAdoption,
      double builtMitigation,
      double traffic) {
    double max = l.vegetation() + Math.max(0, l.remainingLand());
    if (vegetation < l.vegetation() - 1e-9 || vegetation > max + 1e-9)
      throw new IllegalArgumentException("Vegetation increase must use available open land/water");
    for (double v : new double[] {pavementAdoption, builtMitigation, traffic})
      if (v < 0 || v > 100) throw new IllegalArgumentException("Scenario inputs must be 0–100");
    double base = HeatCalculatorService.priority(observedUhi, l);
    var weights = HeatCalculatorService.priorityWeights();
    double scenario =
        HeatCalculatorService.priority(
            observedUhi,
            vegetation,
            l.builtUp() * (1 - builtMitigation / 100),
            l.roadCoverage() * (1 - pavementAdoption / 100),
            traffic,
            weights);
    int b = (int) Math.round(base), s = (int) Math.round(scenario);
    return new SimulationResult(
        base, scenario, s - b, HeatCalculatorService.tier(b), HeatCalculatorService.tier(s));
  }
}
