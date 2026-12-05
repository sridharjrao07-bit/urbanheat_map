package com.uhims.model;

import java.time.Instant;
import java.util.Objects;

public record TemperatureReading(
    long locationId,
    double temperatureC,
    Instant recordedAt,
    ReadingSource source,
    String modelGridCell) {
  public TemperatureReading(
      long locationId, double temperatureC, Instant recordedAt, String source) {
    this(locationId, temperatureC, recordedAt, ReadingSource.fromLabel(source), null);
  }

  public TemperatureReading(
      long locationId, double temperatureC, Instant recordedAt, ReadingSource source) {
    this(locationId, temperatureC, recordedAt, source, null);
  }

  public TemperatureReading(
      long locationId,
      double temperatureC,
      Instant recordedAt,
      String source,
      String modelGridCell) {
    this(locationId, temperatureC, recordedAt, ReadingSource.fromLabel(source), modelGridCell);
  }

  public TemperatureReading {
    if (!Double.isFinite(temperatureC) || temperatureC < -10 || temperatureC > 60)
      throw new IllegalArgumentException("Temperature must be between -10 and 60 °C");
    Objects.requireNonNull(recordedAt, "Recorded time is required");
    if (recordedAt.isAfter(Instant.now()))
      throw new IllegalArgumentException("Recorded time cannot be in the future");
    Objects.requireNonNull(source, "Reading source is required");
  }
}
