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
    double max = l.vegetation() + l.remainingLand();
    if (vegetation < l.vegetation() || vegetation > max)
      throw new IllegalArgumentException("Vegetation increase must use available open land/water");
    for (double v : new double[] {pavementAdoption, builtMitigation, traffic})
      if (v < 0 || v > 100) throw new IllegalArgumentException("Scenario inputs must be 0–100");
    double base = HeatCalculatorService.priority(observedUhi, l),
        h = Math.max(0, Math.min(1, observedUhi / 10));
    double scenario =
        100
            * (.35 * h
                + .30 * (1 - vegetation / 100)
                + .15 * l.builtUp() / 100 * (1 - builtMitigation / 100)
                + .10 * l.roadCoverage() / 100 * (1 - pavementAdoption / 100)
                + .10 * traffic / 100);
    int b = (int) Math.round(base), s = (int) Math.round(scenario);
    return new SimulationResult(
        base, scenario, s - b, HeatCalculatorService.tier(b), HeatCalculatorService.tier(s));
  }
}
