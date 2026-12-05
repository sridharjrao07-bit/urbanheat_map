package com.uhims.model;

public record Location(
    long id,
    String code,
    String name,
    double latitude,
    double longitude,
    AreaType areaType,
    boolean reference,
    double vegetation,
    double builtUp,
    double roadCoverage,
    double traffic) {
  private static final double PERCENT_TOLERANCE = 1e-9;

  public Location {
    if (code != null) code = code.strip();
    if (name != null) name = name.strip();
  }

  public Location(
      long id,
      String code,
      String name,
      double latitude,
      double longitude,
      String areaType,
      boolean reference,
      double vegetation,
      double builtUp,
      double roadCoverage,
      double traffic) {
    this(
        id,
        code,
        name,
        latitude,
        longitude,
        AreaType.fromLabel(areaType),
        reference,
        vegetation,
        builtUp,
        roadCoverage,
        traffic);
  }

  public double remainingLand() {
    return 100 - vegetation - builtUp - roadCoverage;
  }

  public void validate() {
    if (name == null || name.isBlank() || code == null || code.isBlank())
      throw new IllegalArgumentException("Code and name are required");
    if (!Double.isFinite(latitude)
        || !Double.isFinite(longitude)
        || latitude < -90
        || latitude > 90
        || longitude < -180
        || longitude > 180)
      throw new IllegalArgumentException("Coordinates must be finite and within geographic bounds");
    if (areaType == null) throw new IllegalArgumentException("Unknown area type");
    if (!Double.isFinite(vegetation)
        || !Double.isFinite(builtUp)
        || !Double.isFinite(roadCoverage)
        || !Double.isFinite(traffic)
        || vegetation < 0
        || builtUp < 0
        || roadCoverage < 0
        || traffic < 0
        || vegetation > 100
        || builtUp > 100
        || roadCoverage > 100
        || traffic > 100
        || vegetation + builtUp + roadCoverage > 100 + PERCENT_TOLERANCE)
      throw new IllegalArgumentException(
          "Land-use percentages must be 0–100 and total at most 100; traffic index is an independent 0–100 value");
    if (reference != (areaType == AreaType.GREEN_REFERENCE))
      throw new IllegalArgumentException(
          "Reference sites must use Green/Reference area type, and only green sites may be references");
  }
}
