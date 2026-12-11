package com.uhims.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.uhims.model.Location;
import com.uhims.model.ReadingSource;
import com.uhims.model.TemperatureReading;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class EvidenceTierIntegrityTest {
  private static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");
  private static final Instant T0 = Instant.parse("2025-08-15T08:30:00Z"); // 14:00 IST

  private Location urban(double v, double b, double road, double traffic) {
    return new Location(
        1, "LOC-URBAN", "Urban Site", 12.97, 77.59, "Commercial", false, v, b, road, traffic);
  }

  private Location reference() {
    return new Location(
        2, "LOC-REF", "Green Reference", 12.95, 77.58, "Green/Reference", true, 70, 10, 5, 20);
  }

  private Location locDup(long id, String name) {
    return new Location(id, "DUP-" + id, name, 12.97, 77.59, "Commercial", false, 20, 50, 15, 60);
  }

  private Location locDup(long id, boolean ref, double v, double b, double road, double traffic) {
    return new Location(
        id,
        "DUP-REF-" + id,
        "Reference",
        12.95,
        77.58,
        "Green/Reference",
        ref,
        v,
        b,
        road,
        traffic);
  }

  private TemperatureReading reading(
      long locationId, double temp, Instant at, ReadingSource source, String gridCell) {
    return new TemperatureReading(locationId, temp, at, source, gridCell);
  }

  private List<HeatCalculatorService.Site> sites(
      List<TemperatureReading> urbanReadings, List<TemperatureReading> refReadings) {
    List<HeatCalculatorService.Site> out = new ArrayList<>();
    out.add(new HeatCalculatorService.Site(urban(10, 60, 20, 80), urbanReadings));
    out.add(new HeatCalculatorService.Site(reference(), refReadings));
    return out;
  }

  @Test
  void measuredUhiExcludesModeledAndIllustrativeReadings() {
    // Same-slot modeled and illustrative values must not alter the measured pair.
    List<TemperatureReading> urban =
        List.of(
            reading(1, 30.0, T0, ReadingSource.MANUAL, null),
            reading(1, 50.0, T0, ReadingSource.OPEN_METEO_API, "cell-1"),
            reading(1, 55.0, T0, ReadingSource.SEED, null));
    List<TemperatureReading> ref =
        List.of(
            reading(2, 26.0, T0, ReadingSource.MANUAL, null),
            reading(2, 10.0, T0, ReadingSource.OPEN_METEO_API, "cell-1"),
            reading(2, 20.0, T0, ReadingSource.SYNTHETIC, null));
    HeatCalculatorService.Analysis a =
        HeatCalculatorService.analyze(
            sites(urban, ref),
            LocalDate.of(2025, 8, 15),
            HeatCalculatorService.Slot.Afternoon,
            Instant.now());
    assertEquals(4.0, a.sites().get(0).uhi(), 0.001);
    assertEquals(30.0, a.sites().get(0).temperatureC(), 0.001);
    assertEquals("MEASURED", evidence(urban.get(0).source()));
  }

  @Test
  void modeledUrbanWithMeasuredReferenceShowsReferenceOnlyMeanButNoUhi() {
    // A measured reference can be shown alone; it cannot create a measured urban UHI pair.
    List<TemperatureReading> urban =
        List.of(reading(1, 30.0, T0, ReadingSource.OPEN_METEO_API, "cell-1"));
    List<TemperatureReading> ref = List.of(reading(2, 26.0, T0, ReadingSource.MANUAL, null));
    HeatCalculatorService.Analysis a =
        HeatCalculatorService.analyze(
            sites(urban, ref),
            LocalDate.of(2025, 8, 15),
            HeatCalculatorService.Slot.Afternoon,
            Instant.now());
    assertNull(a.sites().get(0).uhi());
    assertTrue(a.baselineResult().displayText().contains("Equal-weight mean"));
    assertTrue(
        a.spatialWarnings().stream().anyMatch(w -> w.contains("Open-Meteo values are modeled")));
  }

  @Test
  void seedReadingsNeverEnterMeasuredUhi() {
    List<TemperatureReading> urban = List.of(reading(1, 30.0, T0, ReadingSource.SEED, null));
    List<TemperatureReading> ref = List.of(reading(2, 26.0, T0, ReadingSource.SEED, null));
    HeatCalculatorService.Analysis a =
        HeatCalculatorService.analyze(
            sites(urban, ref),
            LocalDate.of(2025, 8, 15),
            HeatCalculatorService.Slot.Afternoon,
            Instant.now());
    assertNull(a.sites().get(0).uhi());
    assertTrue(a.spatialWarnings().stream().anyMatch(w -> w.contains("illustrative examples")));
  }

  @Test
  void baselineRequiresTimeMatchedReferenceWithinTolerance() {
    List<TemperatureReading> urban = List.of(reading(1, 30.0, T0, ReadingSource.MANUAL, null));
    List<TemperatureReading> atBoundary =
        List.of(reading(2, 26.0, T0.plusSeconds(30 * 60), ReadingSource.MANUAL, null));
    HeatCalculatorService.Analysis accepted =
        HeatCalculatorService.analyze(
            sites(urban, atBoundary),
            LocalDate.of(2025, 8, 15),
            HeatCalculatorService.Slot.Afternoon,
            Instant.now());
    assertEquals(4.0, accepted.sites().get(0).uhi(), 0.001);

    List<TemperatureReading> outsideBoundary =
        List.of(reading(2, 26.0, T0.plusSeconds(30 * 60 + 1), ReadingSource.MANUAL, null));
    HeatCalculatorService.Analysis a =
        HeatCalculatorService.analyze(
            sites(urban, outsideBoundary),
            LocalDate.of(2025, 8, 15),
            HeatCalculatorService.Slot.Afternoon,
            Instant.now());
    assertNull(a.sites().get(0).uhi());
    assertTrue(a.baselineResult().displayText().contains("Unavailable"));
  }

  @Test
  void sharedGridCellTriggersSpatialIndependenceWarning() {
    String cell = "shared-cell";
    List<TemperatureReading> urban =
        List.of(reading(1, 30.0, T0, ReadingSource.OPEN_METEO_API, cell));
    List<TemperatureReading> ref =
        List.of(reading(2, 26.0, T0, ReadingSource.OPEN_METEO_API, cell));
    HeatCalculatorService.Analysis a =
        HeatCalculatorService.analyze(
            sites(urban, ref),
            LocalDate.of(2025, 8, 15),
            HeatCalculatorService.Slot.Afternoon,
            Instant.now());
    assertTrue(
        a.spatialWarnings().stream().anyMatch(w -> w.contains("share Open-Meteo grid cell")));
  }

  @Test
  void sharedGridCellWarnsByLocationIdEvenWhenNamesAreDuplicate() {
    String cell = "duplicate-name-cell";
    List<TemperatureReading> urbanA =
        List.of(reading(1, 30.0, T0, ReadingSource.OPEN_METEO_API, cell));
    List<TemperatureReading> urbanB =
        List.of(reading(2, 31.0, T0, ReadingSource.OPEN_METEO_API, cell));
    List<TemperatureReading> ref = List.of(reading(3, 26.0, T0, ReadingSource.MANUAL, null));
    List<HeatCalculatorService.Site> siteList = new ArrayList<>();
    siteList.add(new HeatCalculatorService.Site(locDup(1, "Same Name"), urbanA));
    siteList.add(new HeatCalculatorService.Site(locDup(2, "Same Name"), urbanB));
    siteList.add(new HeatCalculatorService.Site(locDup(3, true, 70, 10, 5, 20), ref));
    HeatCalculatorService.Analysis a =
        HeatCalculatorService.analyze(
            siteList,
            LocalDate.of(2025, 8, 15),
            HeatCalculatorService.Slot.Afternoon,
            Instant.now());
    assertTrue(
        a.spatialWarnings().stream().anyMatch(w -> w.contains("share Open-Meteo grid cell")),
        "Expected a grid-cell warning for two distinct sites sharing a name and cell");
  }

  @Test
  void futureReadingsAreExcludedFromAnalysis() {
    Instant future = Instant.now().plusSeconds(3600);
    List<TemperatureReading> urban = List.of(reading(1, 30.0, future, ReadingSource.MANUAL, null));
    List<TemperatureReading> ref = List.of(reading(2, 26.0, T0, ReadingSource.MANUAL, null));
    HeatCalculatorService.Analysis a =
        HeatCalculatorService.analyze(
            sites(urban, ref),
            LocalDate.of(2025, 8, 15),
            HeatCalculatorService.Slot.Afternoon,
            Instant.now());
    assertNull(a.sites().get(0).uhi());
  }

  @Test
  void mixedContextTiersDoNotProduceDisplayedTemperature() {
    String cell = "mixed-cell";
    List<TemperatureReading> urban =
        List.of(
            reading(1, 30.0, T0, ReadingSource.OPEN_METEO_API, cell),
            reading(1, 31.0, T0, ReadingSource.SEED, null));
    List<TemperatureReading> ref = List.of(reading(2, 26.0, T0, ReadingSource.MANUAL, null));
    HeatCalculatorService.Analysis a =
        HeatCalculatorService.analyze(
            sites(urban, ref),
            LocalDate.of(2025, 8, 15),
            HeatCalculatorService.Slot.Afternoon,
            Instant.now());
    // Mixed modeled + illustrative: no displayed temperature, UHI unavailable.
    assertNull(a.sites().get(0).temperatureC());
    assertNull(a.sites().get(0).uhi());
  }

  @Test
  void weightsNormalizeAndInvalidConfigurationFallsBackToDefaults() {
    HeatCalculatorService.PriorityWeights w = HeatCalculatorService.PriorityWeights.defaults();
    assertEquals(1.0, w.sum(), 1e-9);
    HeatCalculatorService.PriorityWeights n =
        new HeatCalculatorService.PriorityWeights(2.0, 1.0, 1.0, 0.0, 0.0).normalized();
    assertEquals(1.0, n.sum(), 1e-9);
    assertEquals(0.5, n.uhi(), 1e-9);
    assertEquals(0.25, n.vegetation(), 1e-9);
    assertEquals(0.25, n.builtUp(), 1e-9);
    java.util.Properties invalid = new java.util.Properties();
    for (String key : List.of("uhi", "vegetation", "builtUp", "road", "traffic")) {
      invalid.setProperty(key, "1");
    }
    invalid.setProperty("road", "-1");
    assertEquals(
        HeatCalculatorService.PriorityWeights.defaults(),
        HeatCalculatorService.loadPriorityWeights(invalid));
  }

  @Test
  void whatIfSimulatorDoesNotMutatePersistedLocation() {
    Location loc = urban(10, 60, 20, 80);
    double beforeVeg = loc.vegetation();
    double beforeBuilt = loc.builtUp();
    new SimulatorService().simulate(loc, 4.0, 15.0, 50.0, 30.0, 60.0);
    assertEquals(beforeVeg, loc.vegetation());
    assertEquals(beforeBuilt, loc.builtUp());
  }

  private static String evidence(ReadingSource source) {
    return switch (source) {
      case MANUAL, CSV -> "MEASURED";
      case OPEN_METEO_API -> "MODELED";
      case SEED, SYNTHETIC -> "ILLUSTRATIVE";
    };
  }

  @Test
  void gridOverlapsReportExplicitOverlapMetadata() {
    String cell = "overlap-cell";
    List<TemperatureReading> urbanA =
        List.of(reading(1, 30.0, T0, ReadingSource.OPEN_METEO_API, cell));
    List<TemperatureReading> urbanB =
        List.of(reading(2, 31.0, T0, ReadingSource.OPEN_METEO_API, cell));
    List<TemperatureReading> solo =
        List.of(reading(3, 26.0, T0, ReadingSource.OPEN_METEO_API, "other-cell"));
    List<HeatCalculatorService.Site> siteList = new ArrayList<>();
    siteList.add(new HeatCalculatorService.Site(locDup(1, "Same Name"), urbanA));
    siteList.add(new HeatCalculatorService.Site(locDup(2, "Same Name"), urbanB));
    siteList.add(new HeatCalculatorService.Site(locDup(3, "Solo"), solo));
    List<HeatCalculatorService.GridOverlap> overlaps =
        HeatCalculatorService.gridOverlaps(
            siteList,
            LocalDate.of(2025, 8, 15),
            HeatCalculatorService.Slot.Afternoon,
            Instant.now());
    assertEquals(1, overlaps.size());
    assertEquals(cell, overlaps.get(0).gridCell());
    assertEquals(2, overlaps.get(0).locationIds().size());
    assertTrue(overlaps.get(0).locationIds().contains(1L));
    assertTrue(overlaps.get(0).locationIds().contains(2L));
  }

  @Test
  void gridOverlapsEmptyWhenNoSharedCell() {
    List<TemperatureReading> urban =
        List.of(reading(1, 30.0, T0, ReadingSource.OPEN_METEO_API, "cell-a"));
    List<TemperatureReading> ref =
        List.of(reading(2, 26.0, T0, ReadingSource.OPEN_METEO_API, "cell-b"));
    List<HeatCalculatorService.Site> siteList = new ArrayList<>();
    siteList.add(new HeatCalculatorService.Site(locDup(1, "A"), urban));
    siteList.add(new HeatCalculatorService.Site(locDup(2, true, 70, 10, 5, 20), ref));
    List<HeatCalculatorService.GridOverlap> overlaps =
        HeatCalculatorService.gridOverlaps(
            siteList,
            LocalDate.of(2025, 8, 15),
            HeatCalculatorService.Slot.Afternoon,
            Instant.now());
    assertTrue(overlaps.isEmpty());
  }

  @Test
  void provenanceLabelReturnsMeasuredModeledIllustrativeOrUnavailable() {
    LocalDate date = LocalDate.of(2025, 8, 15);
    HeatCalculatorService.Slot slot = HeatCalculatorService.Slot.Afternoon;
    HeatCalculatorService.Site measured =
        new HeatCalculatorService.Site(
            locDup(1, "M"), List.of(reading(1, 30.0, T0, ReadingSource.MANUAL, null)));
    assertEquals("MEASURED", HeatCalculatorService.provenanceLabel(measured, date, slot));

    HeatCalculatorService.Site modeled =
        new HeatCalculatorService.Site(
            locDup(2, "Mo"), List.of(reading(2, 30.0, T0, ReadingSource.OPEN_METEO_API, "c")));
    assertEquals("MODELED", HeatCalculatorService.provenanceLabel(modeled, date, slot));

    HeatCalculatorService.Site illustrative =
        new HeatCalculatorService.Site(
            locDup(3, "I"), List.of(reading(3, 30.0, T0, ReadingSource.SEED, null)));
    assertEquals("ILLUSTRATIVE", HeatCalculatorService.provenanceLabel(illustrative, date, slot));

    HeatCalculatorService.Site empty = new HeatCalculatorService.Site(locDup(4, "E"), List.of());
    assertEquals("UNAVAILABLE", HeatCalculatorService.provenanceLabel(empty, date, slot));
  }
}
