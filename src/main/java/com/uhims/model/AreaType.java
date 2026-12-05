package com.uhims.model;

import java.util.Arrays;

public enum AreaType {
  COMMERCIAL("Commercial"),
  RESIDENTIAL("Residential"),
  INDUSTRIAL("Industrial"),
  IT_CORRIDOR("IT Corridor"),
  GREEN_REFERENCE("Green/Reference");

  private final String label;

  AreaType(String label) {
    this.label = label;
  }

  public String label() {
    return label;
  }

  public static AreaType fromLabel(String label) {
    return Arrays.stream(values())
        .filter(areaType -> areaType.label.equals(label))
        .findFirst()
        .orElseThrow(() -> new IllegalArgumentException("Unknown area type: " + label));
  }
}
