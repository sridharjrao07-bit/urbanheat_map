package com.uhims.model;

import java.util.Arrays;

public enum ReadingSource {
  MANUAL("Manual"),
  OPEN_METEO_API("Open-Meteo API"),
  CSV("CSV"),
  SEED("Seed"),
  SYNTHETIC("Synthetic");

  private final String label;

  ReadingSource(String label) {
    this.label = label;
  }

  public String label() {
    return label;
  }

  public static ReadingSource fromLabel(String label) {
    return Arrays.stream(values())
        .filter(source -> source.label.equals(label))
        .findFirst()
        .orElseThrow(() -> new IllegalArgumentException("Unknown reading source: " + label));
  }
}
