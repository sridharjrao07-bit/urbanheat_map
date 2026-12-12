package com.uhims.model;

/** Shared, configurable validation bounds for field and modeled temperature readings. */
public final class TemperatureConstraints {
  private TemperatureConstraints() {}

  public static double minimumC() {
    return configuredBound("uhims.temperature.minC", "UHIMS_TEMP_MIN_C", -10.0);
  }

  public static double maximumC() {
    return configuredBound("uhims.temperature.maxC", "UHIMS_TEMP_MAX_C", 60.0);
  }

  public static void validate(double temperatureC) {
    double minimum = minimumC();
    double maximum = maximumC();
    if (!Double.isFinite(temperatureC) || temperatureC < minimum || temperatureC > maximum) {
      throw new IllegalArgumentException(
          "Temperature must be between " + minimum + " and " + maximum + " °C");
    }
  }

  private static double configuredBound(String property, String environment, double fallback) {
    String value = System.getProperty(property);
    if (value == null || value.isBlank()) value = System.getenv(environment);
    if (value == null || value.isBlank()) return fallback;
    try {
      return Double.parseDouble(value.strip());
    } catch (NumberFormatException ignored) {
      return fallback;
    }
  }
}
