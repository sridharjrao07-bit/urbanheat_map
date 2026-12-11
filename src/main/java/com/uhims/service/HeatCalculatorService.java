package com.uhims.service;

import com.uhims.model.HeatAnalysisResult;
import com.uhims.model.Location;
import com.uhims.model.ReadingSource;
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
import java.util.Properties;
import java.util.logging.Logger;

public final class HeatCalculatorService {
  private static final Logger LOGGER = Logger.getLogger(HeatCalculatorService.class.getName());
  public static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");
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

  private record ReadingsSelection(
      Map<Long, Double> measuredAverages,
      Map<Long, Double> displayedTemperatures,
      List<TemperatureReading> readings) {}

  private record BaselineSummary(
      Double value,
      BaselineResult result,
      Map<Long, Double> siteUhi,
      List<Double> pairedBaselines,
      boolean hasUrbanMeasurements) {}

  public record Analysis(
      LocalDate analyzedDate,
      List<HeatAnalysisResult> sites,
      Double baseline,
      BaselineResult baselineResult,
      int coverage,
      int eligibleSites,
      Double meanTemperature,
      Double meanUhi,
      HeatAnalysisResult hottest,
      List<String> dataSources,
      List<String> spatialWarnings) {}

  public record GridOverlap(String gridCell, List<Long> locationIds) {}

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
        if (input == null) {
          LOGGER.warning(
              "Priority weights unavailable: /priority.properties was not found; using defaults.");
          return defaults();
        }
        var properties = new Properties();
        properties.load(input);
        return loadPriorityWeights(properties);
      } catch (java.io.IOException exception) {
        LOGGER.warning(
            "Priority weights could not be read: " + exception.getMessage() + "; using defaults.");
        return defaults();
      }
    }
  }

  static PriorityWeights loadPriorityWeights(Properties properties) {
    try {
      String[] names = {"uhi", "vegetation", "builtUp", "road", "traffic"};
      double[] values = new double[names.length];
      for (int index = 0; index < names.length; index++) {
        String value = properties.getProperty(names[index]);
        if (value == null || value.isBlank())
          throw new IllegalArgumentException("Missing priority weight: " + names[index]);
        try {
          values[index] = Double.parseDouble(value);
        } catch (NumberFormatException exception) {
          throw new IllegalArgumentException(
              "Invalid number for priority weight '" + names[index] + "': " + value, exception);
        }
      }
      PriorityWeights weights =
          new PriorityWeights(values[0], values[1], values[2], values[3], values[4]);
      if (!Double.isFinite(weights.sum())
          || weights.sum() <= 0
          || java.util.Arrays.stream(values)
              .anyMatch(weight -> !Double.isFinite(weight) || weight < 0))
        throw new IllegalArgumentException(
            "Priority weights must be finite, non-negative, and non-zero in total.");
      return weights.normalized();
    } catch (IllegalArgumentException exception) {
      LOGGER.warning("Invalid priority weights: " + exception.getMessage() + "; using defaults.");
      return PriorityWeights.defaults();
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
    ReadingsSelection selected = selectReadings(sites, date, slot, now);
    BaselineSummary baseline = computeBaseline(sites, selected.measuredAverages(), date, slot);
    List<HeatAnalysisResult> results = scoreSites(sites, selected, baseline);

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
        selected.readings().stream()
            .map(reading -> reading.source().label())
            .distinct()
            .sorted()
            .toList();
    Map<Long, Site> sitesById = new HashMap<>();
    sites.forEach(site -> sitesById.put(site.location().id(), site));
    List<GridOverlap> overlaps = gridOverlapsForReadings(selected.readings());
    List<String> spatialWarnings =
        new ArrayList<>(
            overlaps.stream()
                .map(
                    overlap ->
                        overlap.locationIds().stream()
                                .map(
                                    id ->
                                        sitesById.containsKey(id)
                                            ? sitesById.get(id).location().name()
                                                + " ("
                                                + sitesById.get(id).location().code()
                                                + ")"
                                            : "Unknown site")
                                .collect(java.util.stream.Collectors.joining(", "))
                            + " share Open-Meteo grid cell "
                            + overlap.gridCell()
                            + "; their modeled readings are not independent site-level observations.")
                .toList());
    if (selected.readings().stream().anyMatch(HeatCalculatorService::isModelled))
      spatialWarnings.add(
          "Open-Meteo values are modeled city-level context; they are excluded from site UHI and priority calculations. Use manual or station measurements for site-level comparisons.");
    if (selected.readings().stream().anyMatch(HeatCalculatorService::isIllustrative))
      spatialWarnings.add(
          "Seed and synthetic readings are illustrative examples, not measurements; they are excluded from baseline, UHI, and priority calculations.");
    Map<Double, java.util.Set<String>> legacyTemperatures = new HashMap<>();
    selected.readings().stream()
        .filter(reading -> reading.source() == ReadingSource.OPEN_METEO_API)
        .filter(reading -> reading.modelGridCell() == null || reading.modelGridCell().isBlank())
        .forEach(
            reading -> {
              String name =
                  sitesById.containsKey(reading.locationId())
                      ? sitesById.get(reading.locationId()).location().name()
                      : "Unknown site";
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
    spatialWarnings.addAll(collectAnalysisWarnings(meanUhi, baseline));
    return new Analysis(
        date,
        List.copyOf(results),
        baseline.value(),
        baseline.result(),
        monitored.size(),
        (int) sites.stream().filter(site -> !site.location().reference()).count(),
        meanTemperature,
        meanUhi,
        hottest,
        sources,
        spatialWarnings);
  }

  /** Returns explicit overlap metadata for the selected observation period. */
  public static List<GridOverlap> gridOverlaps(
      List<Site> sites, LocalDate date, Slot slot, Instant now) {
    List<TemperatureReading> readings =
        sites.stream()
            .flatMap(site -> site.readings().stream())
            .filter(reading -> !reading.recordedAt().isAfter(now))
            .filter(reading -> observationDate(reading.recordedAt()).equals(date))
            .filter(reading -> Slot.at(reading.recordedAt().atZone(ZONE).toLocalTime()) == slot)
            .toList();
    return gridOverlapsForReadings(readings);
  }

  private static List<GridOverlap> gridOverlapsForReadings(List<TemperatureReading> readings) {
    Map<String, java.util.Set<Long>> byCell = new java.util.TreeMap<>();
    readings.stream()
        .filter(reading -> reading.source() == ReadingSource.OPEN_METEO_API)
        .filter(reading -> reading.modelGridCell() != null && !reading.modelGridCell().isBlank())
        .forEach(
            reading ->
                byCell
                    .computeIfAbsent(reading.modelGridCell(), ignored -> new java.util.TreeSet<>())
                    .add(reading.locationId()));
    return byCell.entrySet().stream()
        .filter(entry -> entry.getValue().size() > 1)
        .map(entry -> new GridOverlap(entry.getKey(), List.copyOf(entry.getValue())))
        .toList();
  }

  /** Classifies only readings in the requested slot; mixed measured tiers remain measured. */
  public static String provenanceLabel(Site site, LocalDate date, Slot slot) {
    boolean measured = false;
    boolean modeled = false;
    boolean illustrative = false;
    for (TemperatureReading reading : site.readings()) {
      if (!observationDate(reading.recordedAt()).equals(date)) continue;
      if (Slot.at(reading.recordedAt().atZone(ZONE).toLocalTime()) != slot) continue;
      switch (reading.source()) {
        case MANUAL, CSV -> measured = true;
        case OPEN_METEO_API -> modeled = true;
        case SEED, SYNTHETIC -> illustrative = true;
      }
    }
    if (measured) return "MEASURED";
    if (modeled) return "MODELED";
    if (illustrative) return "ILLUSTRATIVE";
    return "UNAVAILABLE";
  }

  private static ReadingsSelection selectReadings(
      List<Site> sites, LocalDate date, Slot slot, Instant now) {
    Map<Long, Double> measuredAverages = new HashMap<>();
    Map<Long, Double> displayedTemperatures = new HashMap<>();
    List<TemperatureReading> selectedReadings = new ArrayList<>();
    for (Site site : sites) {
      List<TemperatureReading> readings =
          site.readings().stream()
              .filter(reading -> !reading.recordedAt().isAfter(now))
              .filter(
                  reading ->
                      observationDate(reading.recordedAt()).equals(date)
                          && Slot.at(reading.recordedAt().atZone(ZONE).toLocalTime()) == slot)
              .toList();
      selectedReadings.addAll(readings);
      if (!readings.isEmpty()) {
        List<TemperatureReading> measurements =
            readings.stream().filter(reading -> !isNonMeasured(reading)).toList();
        if (!measurements.isEmpty()) {
          double measuredAverage = average(measurements);
          measuredAverages.put(site.location().id(), measuredAverage);
          displayedTemperatures.put(site.location().id(), measuredAverage);
        } else {
          // No measured reading for the slot. Show the context temperature only when all
          // selected readings share a single evidence tier; never average modeled together
          // with illustrative, as that mixes provenance tiers into one number.
          java.util.Set<ReadingSource> contextSources =
              readings.stream()
                  .map(TemperatureReading::source)
                  .collect(java.util.stream.Collectors.toSet());
          if (contextSources.size() == 1) {
            displayedTemperatures.put(site.location().id(), average(readings));
          }
          // Mixed context tiers (e.g. Open-Meteo + Seed): no displayed temperature.
          // Measured average is intentionally absent; UHI remains unavailable.
        }
      }
    }
    return new ReadingsSelection(
        measuredAverages, displayedTemperatures, List.copyOf(selectedReadings));
  }

  private static BaselineSummary computeBaseline(
      List<Site> sites, Map<Long, Double> averages, LocalDate date, Slot slot) {
    List<Site> references =
        sites.stream()
            .filter(
                site -> site.location().reference() && averages.containsKey(site.location().id()))
            .toList();
    Double baseline = null;
    BaselineResult baselineResult =
        new BaselineResult.Unavailable(
            "no eligible reference reading in the selected observation period");
    Map<Long, Double> siteUhi = new HashMap<>();
    List<Double> pairedBaselines = new ArrayList<>();
    List<Site> urbanSites = sites.stream().filter(site -> !site.location().reference()).toList();
    boolean hasUrbanMeasurements =
        urbanSites.stream().anyMatch(site -> averages.containsKey(site.location().id()));
    if (hasUrbanMeasurements) {
      List<Site> referenceSites =
          sites.stream().filter(site -> site.location().reference()).toList();
      for (Site urban : urbanSites) {
        List<TemperatureReading> urbanReadings =
            urban.readings().stream()
                .filter(reading -> !isNonMeasured(reading))
                .filter(reading -> observationDate(reading.recordedAt()).equals(date))
                .filter(reading -> Slot.at(reading.recordedAt().atZone(ZONE).toLocalTime()) == slot)
                .toList();
        List<Double> deltas = new ArrayList<>();
        for (TemperatureReading urbanReading : urbanReadings) {
          List<Double> matchedReferences = new ArrayList<>();
          for (Site reference : referenceSites) {
            reference.readings().stream()
                .filter(reading -> !isNonMeasured(reading))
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
        baselineResult =
            new BaselineResult.Observed(
                "Nearest reference readings within "
                    + BASELINE_TOLERANCE.toMinutes()
                    + " minutes (equal weight by reference site)");
      } else {
        baselineResult =
            new BaselineResult.Unavailable(
                "no reference reading within " + BASELINE_TOLERANCE.toMinutes() + " minutes");
      }
    } else if (!references.isEmpty()) {
      baseline =
          references.stream()
              .mapToDouble(site -> averages.get(site.location().id()))
              .average()
              .orElseThrow();
      baselineResult =
          new BaselineResult.Observed(
              "Equal-weight mean of " + references.size() + " monitored green reference sites");
    }
    return new BaselineSummary(
        baseline, baselineResult, siteUhi, pairedBaselines, hasUrbanMeasurements);
  }

  private static List<HeatAnalysisResult> scoreSites(
      List<Site> sites, ReadingsSelection selected, BaselineSummary baseline) {
    List<HeatAnalysisResult> results = new ArrayList<>();
    for (Site site : sites) {
      Double temperature = selected.displayedTemperatures().get(site.location().id());
      Double measuredTemperature = selected.measuredAverages().get(site.location().id());
      Double uhi =
          site.location().reference()
              ? null
              : baseline.hasUrbanMeasurements()
                  ? baseline.siteUhi().get(site.location().id())
                  : baseline.value() == null || measuredTemperature == null
                      ? null
                      : measuredTemperature - baseline.value();
      Double score =
          baseline.value() == null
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
              site.location().reference()
                  ? "Reference (baseline)"
                  : uhi == null ? "Unavailable" : zone(uhi)));
    }
    return List.copyOf(results);
  }

  private static List<String> collectAnalysisWarnings(Double meanUhi, BaselineSummary baseline) {
    List<String> warnings = new ArrayList<>();
    if (meanUhi != null && meanUhi < 0)
      warnings.add(
          "Monitored non-reference sites average cooler than the green reference baseline; check data source and coverage before interpretation.");
    if (baseline.hasUrbanMeasurements() && baseline.pairedBaselines().isEmpty())
      warnings.add(
          "No reference reading matched the selected observation within "
              + BASELINE_TOLERANCE.toMinutes()
              + " minutes; baseline, UHI, and priority scores are unavailable.");
    return warnings;
  }

  private static boolean isModelled(TemperatureReading reading) {
    return reading.source() == ReadingSource.OPEN_METEO_API;
  }

  private static boolean isIllustrative(TemperatureReading reading) {
    return reading.source() == ReadingSource.SEED || reading.source() == ReadingSource.SYNTHETIC;
  }

  private static boolean isNonMeasured(TemperatureReading reading) {
    return isModelled(reading) || isIllustrative(reading);
  }

  private static double average(List<TemperatureReading> readings) {
    return readings.stream().mapToDouble(TemperatureReading::temperatureC).average().orElseThrow();
  }

  private static Duration loadBaselineTolerance() {
    try (var input = HeatCalculatorService.class.getResourceAsStream("/priority.properties")) {
      if (input == null) return Duration.ofMinutes(30);
      var properties = new java.util.Properties();
      properties.load(input);
      long minutes = Long.parseLong(properties.getProperty("baselineToleranceMinutes", "30"));
      if (minutes < 0) throw new IllegalArgumentException("Baseline tolerance cannot be negative.");
      return Duration.ofMinutes(minutes);
    } catch (java.io.IOException | IllegalArgumentException exception) {
      LOGGER.warning(
          "Invalid baseline tolerance configuration; using 30 minutes: " + exception.getMessage());
      return Duration.ofMinutes(30);
    }
  }
}
