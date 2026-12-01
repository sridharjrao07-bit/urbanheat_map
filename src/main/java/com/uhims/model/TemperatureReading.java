package com.uhims.model;

import java.time.Instant;

public record TemperatureReading(
    long locationId, double temperatureC, Instant recordedAt, String source, String modelGridCell) {
  public TemperatureReading(
      long locationId, double temperatureC, Instant recordedAt, String source) {
    this(locationId, temperatureC, recordedAt, source, null);
  }

  public TemperatureReading {
    if (!Double.isFinite(temperatureC))
      throw new IllegalArgumentException("Temperature must be finite");
  }
}
