package com.uhims.model;

public record SimulationResult(
    double baselineScore,
    double scenarioScore,
    int change,
    String baselineTier,
    String scenarioTier) {}
