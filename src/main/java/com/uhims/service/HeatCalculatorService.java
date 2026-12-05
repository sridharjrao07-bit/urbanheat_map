package com.uhims.service;

import com.uhims.model.HeatAnalysisResult;
import com.uhims.model.Location;
import com.uhims.model.TemperatureReading;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class HeatCalculatorService {
  public static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");
  public static final Duration MAX_BASELINE_AGE = Duration.ofHours(24);
  private static final Duration BASELINE_TOLERANCE = loadBaselineTolerance();
  private static final PriorityWeights WEIGHTS = PriorityWeights.load();

  private HeatCalculatorService() {}

  public enum Slot {
    Morning,
    Afternoon,
    Night;

    public static Slot at(LocalTime time) {
      if (!time.isBefore(LocalTime.of(6, 0)) && time.isBefore(LocalTime.NOON)) return Morning;
      if (!time.isBefore(LocalTime.NOON) && time.isBefore(LocalTime.of(18, 0))) return Afternoon;
      return Night;
    }
  }

  public record Site(Location location, List<TemperatureReading> readings) {}

  public record Analysis(
      LocalDate analyzedDate,
      List<HeatAnalysisResult> sites,
      Double baseline,
      String provenance,
      int coverage,
      int eligibleSites,
      Double meanTemperature,
      Double meanUhi,
      HeatAnalysisResult hottest,
      List<String> dataSources,
      List<String> spatialWarnings) {}

  public record PriorityWeights(
      double uhi, double vegetation, double builtUp, double road, double traffic) {
    public static PriorityWeights defaults() {
      return new PriorityWeights(.35, .30, .15, .10, .10);
    }

    public double sum() {
      return uhi + vegetation + builtUp + road + traffic;
    }

    public PriorityWeights normalized() {
      double total = sum();
      return new PriorityWeights(
          uhi / total, vegetation / total, builtUp / total, road / total, traffic / total);
    }

    private static PriorityWeights load() {
      try (var input = HeatCalculatorService.class.getResourceAsStream("/priority.properties")) {
        if (input == null) return defaults();
        var properties = new java.util.Properties();
        properties.load(input);
        PriorityWeights weights =
            new PriorityWeights(
                Double.parseDouble(properties.getProperty("uhi")),
                Double.parseDouble(properties.getProperty("vegetation")),
                Double.parseDouble(properties.getProperty("builtUp")),
                Double.parseDouble(properties.getProperty("road")),
                Double.parseDouble(properties.getProperty("traffic")));
        if (!Double.isFinite(weights.sum())
            || weights.sum() <= 0
            || List.of(
                    weights.uhi, weights.vegetation, weights.builtUp, weights.road, weights.traffic)
                .stream()
                .anyMatch(weight -> !Double.isFinite(weight) || weight < 0)) {
          throw new IllegalArgumentException("Priority weights must be finite and non-negative.");
        }
        return weights.normalized();
      } catch (Exception ignored) {
        return defaults();
      }
    }
  }

  public static PriorityWeights priorityWeights() {
    return WEIGHTS;
  }

  public static String zone(double uhi) {
    if (uhi < 2) return "Low";
    if (uhi < 4) return "Moderate";
    if (uhi < 6) return "High";
    return "Very High";
  }

  public static String tier(int score) {
    if (score <= 25) return "Maintain Current Conditions";
    if (score <= 50) return "Moderate Improvements";
    if (score <= 75) return "High Priority Improvements";
    return "Urgent Improvements";
  }

  public static int roundedPriority(double score) {
    return (int) Math.round(score);
  }

  public static double priority(double uhi, Location location) {
    return priority(uhi, location, WEIGHTS);
  }

  static double priority(double uhi, Location location, PriorityWeights weights) {
    return priority(
        uhi,
        location.vegetation(),
        location.builtUp(),
        location.roadCoverage(),
        location.traffic(),
        weights);
  }

  public static double priority(
      double uhi,
      double vegetation,
      double builtUp,
      double roadCoverage,
      double traffic,
      PriorityWeights weights) {
    double heat = Math.max(0, Math.min(1, uhi / 10));
    return 100
        * (weights.uhi * heat
            + weights.vegetation * (1 - vegetation / 100)
            + weights.builtUp * builtUp / 100
            + weights.road * roadCoverage / 100
            + weights.traffic * traffic / 100);
  }

  public static double uhiContribution(double uhi) {
    return WEIGHTS.uhi() * Math.max(0, Math.min(1, uhi / 10)) * 100;
  }

  /** Early-morning observations belong to the night that began on the prior evening. */
  public static LocalDate observationDate(Instant recordedAt) {
    ZonedDateTime local = recordedAt.atZone(ZONE);
    if (Slot.at(local.toLocalTime()) == Slot.Night
        && local.toLocalTime().isBefore(LocalTime.of(6, 0))) {
      return local.toLocalDate().minusDays(1);
    }
    return local.toLocalDate();
  }

  public static Analysis analyze(List<Site> sites, LocalDate date, Slot slot, Instant now) {
    Map<Long, Double> averages = new HashMap<>();
    Map<Long, Double> displayedTemperatures = new HashMap<>();
    List<TemperatureReading> selectedReadings = new ArrayList<>();
    for (Site site : sites) {
      List<TemperatureReading> readings =
          site.readings().stream()
              .filter(
                  reading ->
                      observationDate(reading.recordedAt()).equals(date)
                          && Slot.at(reading.recordedAt().atZone(ZONE).toLocalTime()) == slot)
              .toList();
      selectedReadings.addAll(readings);
      if (!readings.isEmpty()) {
        List<TemperatureReading> siteMeasurements =
            readings.stream().filter(reading -> !isModelled(reading)).toList();
        List<TemperatureReading> displayedReadings =
            siteMeasurements.isEmpty() ? readings : siteMeasurements;
        double displayedMean = average(displayedReadings);
        displayedTemperatures.put(site.location().id(), displayedMean);
        if (!siteMeasurements.isEmpty())
          averages.put(site.location().id(), average(siteMeasurements));
      }
    }

    List<Site> references =
        sites.stream()
            .filter(
                site -> site.location().reference() && averages.containsKey(site.location().id()))
            .toList();
    Double baseline = null;
    String provenance = "Unavailable: no eligible reference reading";
    Map<Long, Double> siteUhi = new HashMap<>();
    List<Double> pairedBaselines = new ArrayList<>();
    List<Site> urbanSites = sites.stream().filter(site -> !site.location().reference()).toList();
    boolean hasUrbanMeasurements =
        urbanSites.stream().anyMatch(site -> averages.containsKey(site.location().id()));
    if (hasUrbanMeasurements) {
      for (Site urban : urbanSites) {
        List<TemperatureReading> urbanReadings =
            urban.readings().stream()
                .filter(reading -> !isModelled(reading))
                .filter(reading -> observationDate(reading.recordedAt()).equals(date))
                .filter(reading -> Slot.at(reading.recordedAt().atZone(ZONE).toLocalTime()) == slot)
                .toList();
        List<Double> deltas = new ArrayList<>();
        for (TemperatureReading urbanReading : urbanReadings) {
          List<Double> matchedReferences = new ArrayList<>();
          for (Site reference : sites.stream().filter(s -> s.location().reference()).toList()) {
            reference.readings().stream()
                .filter(reading -> !isModelled(reading))
                .filter(
                    reading ->
                        Math.abs(
                                Duration.between(reading.recordedAt(), urbanReading.recordedAt())
                                    .toMillis())
                            <= BASELINE_TOLERANCE.toMillis())
                .min(
                    Comparator.comparingLong(
                            (TemperatureReading reading) ->
                                Math.abs(
                                    Duration.between(
                                            reading.recordedAt(), urbanReading.recordedAt())
                                        .toMillis()))
                        .thenComparing(TemperatureReading::recordedAt))
                .ifPresent(reading -> matchedReferences.add(reading.temperatureC()));
          }
          if (!matchedReferences.isEmpty()) {
            double matchedBaseline =
                matchedReferences.stream().mapToDouble(Double::doubleValue).average().orElseThrow();
            pairedBaselines.add(matchedBaseline);
            deltas.add(urbanReading.temperatureC() - matchedBaseline);
          }
        }
        if (!deltas.isEmpty())
          siteUhi.put(
              urban.location().id(),
              deltas.stream().mapToDouble(Double::doubleValue).average().orElseThrow());
      }
      if (!pairedBaselines.isEmpty()) {
        baseline =
            pairedBaselines.stream().mapToDouble(Double::doubleValue).average().orElseThrow();
        provenance =
            "Nearest reference readings within "
                + BASELINE_TOLERANCE.toMinutes()
                + " minutes (equal weight by reference site)";
      } else {
        boolean staleReferenceExists =
            sites.stream()
                .filter(site -> site.location().reference())
                .flatMap(site -> site.readings().stream())
                .filter(reading -> !isModelled(reading))
                .anyMatch(
                    reading ->
                        Duration.between(reading.recordedAt(), now).compareTo(MAX_BASELINE_AGE)
                            > 0);
        provenance =
            "Unavailable: no reference reading within "
                + BASELINE_TOLERANCE.toMinutes()
                + " minutes"
                + (staleReferenceExists
                    ? "; latest eligible reference reading is older than 24 h"
                    : "");
      }
    } else if (!references.isEmpty()) {
      baseline =
          references.stream()
              .mapToDouble(site -> averages.get(site.location().id()))
              .average()
              .orElseThrow();
      provenance = "Equal-weight mean of " + references.size() + " monitored green reference sites";
    } else {
      Instant cutoff = cutoff(date, slot, now);
      record Candidate(Site site, TemperatureReading reading) {}
      Candidate latest =
          sites.stream()
              .filter(site -> site.location().reference())
              .flatMap(
                  site ->
                      site.readings().stream()
                          .filter(reading -> !isModelled(reading))
                          .filter(reading -> !reading.recordedAt().isAfter(cutoff))
                          .map(reading -> new Candidate(site, reading)))
              .max(Comparator.comparing(candidate -> candidate.reading().recordedAt()))
              .orElse(null);
      if (latest != null) {
        long age = Duration.between(latest.reading().recordedAt(), now).toHours();
        if (Duration.between(latest.reading().recordedAt(), now).compareTo(MAX_BASELINE_AGE) <= 0) {
          baseline = latest.reading().temperatureC();
          provenance =
              "Fallback: "
                  + latest.site().location().name()
                  + " at "
                  + latest.reading().recordedAt()
                  + " (age "
                  + age
                  + " h)";
        } else {
          provenance = "Unavailable: latest eligible reference reading is older than 24 h";
        }
      }
    }

    List<HeatAnalysisResult> results = new ArrayList<>();
    for (Site site : sites) {
      Double temperature = displayedTemperatures.get(site.location().id());
      Double measuredTemperature = averages.get(site.location().id());
      Double uhi =
          hasUrbanMeasurements && !site.location().reference()
              ? siteUhi.get(site.location().id())
              : baseline == null || measuredTemperature == null
                  ? null
                  : measuredTemperature - baseline;
      Double score =
          baseline == null
                  || measuredTemperature == null
                  || uhi == null
                  || site.location().reference()
              ? null
              : priority(uhi, site.location());
      int rounded = score == null ? 0 : roundedPriority(score);
      results.add(
          new HeatAnalysisResult(
              site.location(),
              temperature,
              uhi,
              score,
              rounded,
              score == null ? "Unavailable" : tier(rounded),
              uhi == null ? "Unavailable" : zone(uhi)));
    }

    List<HeatAnalysisResult> monitored =
        results.stream()
            .filter(result -> !result.location().reference() && result.uhi() != null)
            .toList();
    Double meanTemperature =
        monitored.isEmpty()
            ? null
            : monitored.stream()
                .mapToDouble(HeatAnalysisResult::temperatureC)
                .average()
                .orElseThrow();
    Double meanUhi =
        monitored.stream()
            .filter(result -> result.uhi() != null)
            .mapToDouble(HeatAnalysisResult::uhi)
            .average()
            .stream()
            .boxed()
            .findFirst()
            .orElse(null);
    HeatAnalysisResult hottest =
        monitored.stream().max(Comparator.comparing(result -> result.temperatureC())).orElse(null);
    List<String> sources =
        selectedReadings.stream().map(TemperatureReading::source).distinct().sorted().toList();
    Map<String, java.util.Set<String>> locationsByGridCell = new HashMap<>();
    selectedReadings.stream()
        .filter(reading -> "Open-Meteo API".equals(reading.source()))
        .filter(reading -> reading.modelGridCell() != null && !reading.modelGridCell().isBlank())
        .forEach(
            reading ->
                locationsByGridCell
                    .computeIfAbsent(reading.modelGridCell(), ignored -> new java.util.TreeSet<>())
                    .add(
                        sites.stream()
                            .filter(site -> site.location().id() == reading.locationId())
                            .map(site -> site.location().name())
                            .findFirst()
                            .orElse("Unknown site")));
    List<String> spatialWarnings =
        new ArrayList<>(
            locationsByGridCell.entrySet().stream()
                .filter(entry -> entry.getValue().size() > 1)
                .map(
                    entry ->
                        String.join(", ", entry.getValue())
                            + " share Open-Meteo grid cell "
                            + entry.getKey()
                            + "; their modeled readings are not independent site-level observations.")
                .toList());
    if (selectedReadings.stream().anyMatch(HeatCalculatorService::isModelled))
      spatialWarnings.add(
          "Open-Meteo values are modeled city-level context; they are excluded from site UHI and priority calculations. Use manual or station measurements for site-level comparisons.");
    Map<Double, java.util.Set<String>> legacyTemperatures = new HashMap<>();
    selectedReadings.stream()
        .filter(reading -> "Open-Meteo API".equals(reading.source()))
        .filter(reading -> reading.modelGridCell() == null || reading.modelGridCell().isBlank())
        .forEach(
            reading -> {
              String name =
                  sites.stream()
                      .filter(site -> site.location().id() == reading.locationId())
                      .map(site -> site.location().name())
                      .findFirst()
                      .orElse("Unknown site");
              double rounded = Math.round(reading.temperatureC() * 100.0) / 100.0;
              legacyTemperatures
                  .computeIfAbsent(rounded, ignored -> new java.util.TreeSet<>())
                  .add(name);
            });
    legacyTemperatures.entrySet().stream()
        .filter(entry -> entry.getValue().size() >= 3)
        .forEach(
            entry ->
                spatialWarnings.add(
                    entry.getValue().size()
                        + " legacy Open-Meteo readings equal "
                        + String.format(java.util.Locale.ROOT, "%.2f", entry.getKey())
                        + " °C, but have no grid-cell metadata; treat them as city-level context."));
    if (meanUhi != null && meanUhi < 0)
      spatialWarnings.add(
          "Monitored non-reference sites average cooler than the green reference baseline; check data source and coverage before interpretation.");
    if (provenance.contains("older than 24 h"))
      spatialWarnings.add(
          "Reference reading is older than 24 hours; baseline, UHI, and priority scores are unavailable until a fresh reference reading is recorded.");
    return new Analysis(
        date,
        List.copyOf(results),
        baseline,
        provenance,
        monitored.size(),
        (int) sites.stream().filter(site -> !site.location().reference()).count(),
        meanTemperature,
        meanUhi,
        hottest,
        sources,
        spatialWarnings);
  }

  private static boolean isModelled(TemperatureReading reading) {
    return "Open-Meteo API".equalsIgnoreCase(reading.source());
  }

  private static double average(List<TemperatureReading> readings) {
    return readings.stream().mapToDouble(TemperatureReading::temperatureC).average().orElseThrow();
  }

  private static Instant cutoff(LocalDate date, Slot slot, Instant now) {
    LocalDate nextDay = slot == Slot.Night ? date.plusDays(1) : date;
    LocalTime endTime =
        switch (slot) {
          case Morning -> LocalTime.NOON;
          case Afternoon -> LocalTime.of(18, 0);
          case Night -> LocalTime.of(6, 0);
        };
    Instant periodEnd = nextDay.atTime(endTime).atZone(ZONE).toInstant().minusNanos(1);
    return periodEnd.isAfter(now) ? now : periodEnd;
  }

  private static Duration loadBaselineTolerance() {
    try (var input = HeatCalculatorService.class.getResourceAsStream("/priority.properties")) {
      if (input == null) return Duration.ofMinutes(30);
      var properties = new java.util.Properties();
      properties.load(input);
      long minutes = Long.parseLong(properties.getProperty("baselineToleranceMinutes", "30"));
      if (minutes < 0) throw new IllegalArgumentException("Baseline tolerance cannot be negative.");
      return Duration.ofMinutes(minutes);
    } catch (Exception ignored) {
      return Duration.ofMinutes(30);
    }
  }
}
