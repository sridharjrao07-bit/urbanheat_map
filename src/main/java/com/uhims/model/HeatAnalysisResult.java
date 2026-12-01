package com.uhims.model;

public record HeatAnalysisResult(
    Location location,
    Double temperatureC,
    Double uhi,
    Double priority,
    int roundedPriority,
    String tier,
    String zone) {}
