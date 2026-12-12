package com.uhims.model;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class TemperatureConstraintsTest {
  @AfterEach
  void clearBounds() {
    System.clearProperty("uhims.temperature.minC");
    System.clearProperty("uhims.temperature.maxC");
  }

  @Test
  void defaultBoundsRejectImplausibleReadings() {
    assertThrows(
        IllegalArgumentException.class,
        () -> new TemperatureReading(1, -500, Instant.now(), "Manual"));
    assertThrows(
        IllegalArgumentException.class,
        () -> new TemperatureReading(1, Double.NaN, Instant.now(), "Manual"));
  }

  @Test
  void configuredBoundsApplyToEveryReading() {
    System.setProperty("uhims.temperature.minC", "20");
    System.setProperty("uhims.temperature.maxC", "30");
    assertDoesNotThrow(() -> new TemperatureReading(1, 25, Instant.now(), "Manual"));
    assertThrows(
        IllegalArgumentException.class,
        () -> new TemperatureReading(1, 35, Instant.now(), "Manual"));
  }
}
