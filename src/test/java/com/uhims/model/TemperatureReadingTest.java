package com.uhims.model;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class TemperatureReadingTest {
  @Test
  void acceptsPlausibleValuesAndRejectsImpossibleTemperaturesAndFutureTimes() {
    Instant now = Instant.now();
    assertDoesNotThrow(() -> new TemperatureReading(1, -10, now, "Manual"));
    assertDoesNotThrow(() -> new TemperatureReading(1, 60, now, "Manual"));
    assertThrows(
        IllegalArgumentException.class, () -> new TemperatureReading(1, -10.01, now, "Manual"));
    assertThrows(
        IllegalArgumentException.class, () -> new TemperatureReading(1, 60.01, now, "Manual"));
    assertThrows(
        IllegalArgumentException.class,
        () -> new TemperatureReading(1, 25, now.plusSeconds(60), "Manual"));
  }
}
