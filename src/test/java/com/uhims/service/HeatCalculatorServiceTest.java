package com.uhims.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.uhims.model.Location;
import com.uhims.model.ReadingSource;
import com.uhims.model.TemperatureReading;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;

class HeatCalculatorServiceTest {
  Location loc(long id, boolean ref, double v, double b, double road, double traffic) {
    return new Location(
        id,
        "L" + id,
        "site" + id,
        12,
        77,
        ref ? "Green/Reference" : "Residential",
        ref,
        v,
        b,
        road,
        traffic);
  }

  @Test
  void thresholdBoundaries() {
    assertEquals("Low", HeatCalculatorService.zone(1.999));
    assertEquals("Moderate", HeatCalculatorService.zone(2));
    assertEquals("High", HeatCalculatorService.zone(4));
    assertEquals("Very High", HeatCalculatorService.zone(6));
  }

  @Test
  void malformedPriorityWeightLogsReasonAndFallsBack() {
    Properties properties = weightsProperties("invalid", "0.30", "0.15", "0.10", "0.10");
    assertPriorityWeightFallback(properties, "Invalid number for priority weight 'uhi'");
  }

  @Test
  void negativePriorityWeightLogsReasonAndFallsBack() {
    Properties properties = weightsProperties("-0.35", "0.30", "0.15", "0.10", "0.10");
    assertPriorityWeightFallback(properties, "finite, non-negative");
  }

  @Test
  void missingPriorityWeightLogsReasonAndFallsBack() {
    assertPriorityWeightFallback(new Properties(), "Missing priority weight: uhi");
  }

  private Properties weightsProperties(
      String uhi, String vegetation, String builtUp, String road, String traffic) {
    Properties properties = new Properties();
    properties.setProperty("uhi", uhi);
    properties.setProperty("vegetation", vegetation);
    properties.setProperty("builtUp", builtUp);
    properties.setProperty("road", road);
    properties.setProperty("traffic", traffic);
    return properties;
  }

  private void assertPriorityWeightFallback(Properties properties, String reason) {
    Logger logger = Logger.getLogger(HeatCalculatorService.class.getName());
    List<LogRecord> records = new ArrayList<>();
    Handler handler =
        new Handler() {
          @Override
          public void publish(LogRecord record) {
            records.add(record);
          }

          @Override
          public void flush() {}

          @Override
          public void close() {}
        };
    logger.addHandler(handler);
    try {
      assertEquals(
          HeatCalculatorService.PriorityWeights.defaults(),
          HeatCalculatorService.loadPriorityWeights(properties));
    } finally {
      logger.removeHandler(handler);
    }
    assertTrue(
        records.stream()
            .anyMatch(
                record ->
                    record.getLevel().intValue() >= Level.WARNING.intValue()
                        && record.getMessage().contains(reason)));
  }

  @Test
  void slotBoundariesAreCentralized() {
    assertEquals(
        HeatCalculatorService.Slot.Night, HeatCalculatorService.Slot.at(LocalTime.of(5, 59)));
    assertEquals(
        HeatCalculatorService.Slot.Morning, HeatCalculatorService.Slot.at(LocalTime.of(6, 0)));
    assertEquals(
        HeatCalculatorService.Slot.Morning, HeatCalculatorService.Slot.at(LocalTime.of(11, 59)));
    assertEquals(
        HeatCalculatorService.Slot.Afternoon, HeatCalculatorService.Slot.at(LocalTime.NOON));
    assertEquals(
        HeatCalculatorService.Slot.Afternoon, HeatCalculatorService.Slot.at(LocalTime.of(17, 59)));
    assertEquals(
        HeatCalculatorService.Slot.Night, HeatCalculatorService.Slot.at(LocalTime.of(18, 0)));
  }

  @Test
  void earlyMorningNightReadingsBelongToThePreviousEvening() {
    LocalDate night = LocalDate.of(2025, 8, 15);
    Instant beforeDawn =
        night.plusDays(1).atTime(2, 0).atZone(HeatCalculatorService.ZONE).toInstant();
    assertEquals(night, HeatCalculatorService.observationDate(beforeDawn));
    var reference =
        new HeatCalculatorService.Site(
            loc(1, true, 70, 10, 5, 20),
            List.of(new TemperatureReading(1, 24, beforeDawn, "Manual")));
    var city =
        new HeatCalculatorService.Site(
            loc(2, false, 10, 60, 20, 80),
            List.of(new TemperatureReading(2, 29, beforeDawn, "Manual")));
    var result =
        HeatCalculatorService.analyze(
            List.of(reference, city),
            night,
            HeatCalculatorService.Slot.Night,
            beforeDawn.plusSeconds(1));
    assertEquals(24, result.baseline());
    assertEquals(5, result.sites().get(1).uhi());
  }

  @Test
  void siteReadingWithoutReferenceWithinThirtyMinutesHasUnavailableUhiAndPriority() {
    LocalDate date = LocalDate.of(2025, 8, 15);
    Instant morning = date.atTime(8, 0).atZone(HeatCalculatorService.ZONE).toInstant();
    Instant afternoon = date.atTime(14, 0).atZone(HeatCalculatorService.ZONE).toInstant();
    var reference =
        new HeatCalculatorService.Site(
            loc(1, true, 70, 10, 5, 20), List.of(new TemperatureReading(1, 24, morning, "Manual")));
    var urban =
        new HeatCalculatorService.Site(
            loc(2, false, 10, 60, 20, 80),
            List.of(new TemperatureReading(2, 29, afternoon, "Manual")));

    var analysis =
        HeatCalculatorService.analyze(
            List.of(reference, urban),
            date,
            HeatCalculatorService.Slot.Afternoon,
            afternoon.plus(Duration.ofMinutes(5)));

    assertNull(analysis.sites().get(1).uhi());
    assertNull(analysis.sites().get(1).priority());
    assertEquals("Unavailable", analysis.sites().get(1).tier());
  }

  @Test
  void matchedReferenceWithinThirtyMinutesProducesUhi() {
    LocalDate date = LocalDate.of(2025, 8, 15);
    Instant referenceTime = date.atTime(13, 45).atZone(HeatCalculatorService.ZONE).toInstant();
    Instant siteTime = date.atTime(14, 0).atZone(HeatCalculatorService.ZONE).toInstant();
    var reference =
        new HeatCalculatorService.Site(
            loc(1, true, 70, 10, 5, 20),
            List.of(new TemperatureReading(1, 24, referenceTime, "Manual")));
    var urban =
        new HeatCalculatorService.Site(
            loc(2, false, 10, 60, 20, 80),
            List.of(new TemperatureReading(2, 29, siteTime, "Manual")));

    var analysis =
        HeatCalculatorService.analyze(
            List.of(reference, urban),
            date,
            HeatCalculatorService.Slot.Afternoon,
            siteTime.plus(Duration.ofMinutes(1)));

    assertEquals(24, analysis.baseline());
    assertInstanceOf(BaselineResult.Observed.class, analysis.baselineResult());
    assertEquals(5, analysis.sites().get(1).uhi());
    assertNotNull(analysis.sites().get(1).priority());
  }

  @Test
  void multipleReferenceReadingsUseTheNearestTimestamp() {
    LocalDate date = LocalDate.of(2025, 8, 15);
    Instant earlier = date.atTime(13, 40).atZone(HeatCalculatorService.ZONE).toInstant();
    Instant nearest = date.atTime(13, 55).atZone(HeatCalculatorService.ZONE).toInstant();
    Instant siteTime = date.atTime(14, 0).atZone(HeatCalculatorService.ZONE).toInstant();
    var reference =
        new HeatCalculatorService.Site(
            loc(1, true, 70, 10, 5, 20),
            List.of(
                new TemperatureReading(1, 20, earlier, "Manual"),
                new TemperatureReading(1, 27, nearest, "Manual")));
    var urban =
        new HeatCalculatorService.Site(
            loc(2, false, 10, 60, 20, 80),
            List.of(new TemperatureReading(2, 30, siteTime, "Manual")));

    var analysis =
        HeatCalculatorService.analyze(
            List.of(reference, urban),
            date,
            HeatCalculatorService.Slot.Afternoon,
            siteTime.plus(Duration.ofMinutes(1)));

    assertEquals(27, analysis.baseline());
    assertEquals(3, analysis.sites().get(1).uhi());
  }

  @Test
  void analysisRetainsSharedOpenMeteoGridWarningsForTheReport() {
    LocalDate date = LocalDate.of(2025, 8, 15);
    Instant time = date.atTime(14, 0).atZone(HeatCalculatorService.ZONE).toInstant();
    var first =
        new HeatCalculatorService.Site(
            loc(1, false, 20, 50, 15, 60),
            List.of(new TemperatureReading(1, 28, time, "Open-Meteo API", "12.0,77.0")));
    var second =
        new HeatCalculatorService.Site(
            loc(2, false, 30, 40, 10, 50),
            List.of(new TemperatureReading(2, 28, time, "Open-Meteo API", "12.0,77.0")));
    var result =
        HeatCalculatorService.analyze(
            List.of(first, second),
            date,
            HeatCalculatorService.Slot.Afternoon,
            time.plusSeconds(1));
    assertTrue(result.spatialWarnings().size() >= 1);
    assertTrue(result.spatialWarnings().get(0).contains("share Open-Meteo grid cell"));
    assertTrue(result.spatialWarnings().get(0).contains("site1"));
    assertTrue(result.spatialWarnings().get(0).contains("site2"));
  }

  @Test
  void modeledTemperaturesRemainContextAndCannotCreateSiteUhi() {
    LocalDate date = LocalDate.of(2025, 8, 15);
    Instant time = date.atTime(14, 0).atZone(HeatCalculatorService.ZONE).toInstant();
    var reference =
        new HeatCalculatorService.Site(
            loc(1, true, 70, 10, 5, 20),
            List.of(new TemperatureReading(1, 25, time, "Open-Meteo API", "12.0,77.0")));
    var urban =
        new HeatCalculatorService.Site(
            loc(2, false, 10, 60, 20, 80),
            List.of(new TemperatureReading(2, 29, time, "Open-Meteo API", "12.1,77.1")));
    var analysis =
        HeatCalculatorService.analyze(
            List.of(reference, urban),
            date,
            HeatCalculatorService.Slot.Afternoon,
            time.plusSeconds(1));

    assertNull(analysis.baseline());
    assertEquals(29, analysis.sites().get(1).temperatureC());
    assertNull(analysis.sites().get(1).uhi());
    assertTrue(analysis.spatialWarnings().stream().anyMatch(w -> w.contains("city-level context")));
  }

  @Test
  void seedReadingsRemainVisibleButCannotCreateMeasuredUhi() {
    LocalDate date = LocalDate.of(2025, 8, 15);
    Instant time = date.atTime(14, 0).atZone(HeatCalculatorService.ZONE).toInstant();
    var reference =
        new HeatCalculatorService.Site(
            loc(1, true, 70, 10, 5, 20), List.of(new TemperatureReading(1, 25, time, "Seed")));
    var urban =
        new HeatCalculatorService.Site(
            loc(2, false, 10, 60, 20, 80), List.of(new TemperatureReading(2, 31, time, "Seed")));

    var analysis =
        HeatCalculatorService.analyze(
            List.of(reference, urban),
            date,
            HeatCalculatorService.Slot.Afternoon,
            time.plusSeconds(1));

    assertEquals(31, analysis.sites().get(1).temperatureC());
    assertNull(analysis.baseline());
    assertNull(analysis.sites().get(1).uhi());
    assertTrue(analysis.dataSources().contains(ReadingSource.SEED.label()));
    assertTrue(analysis.spatialWarnings().stream().anyMatch(w -> w.contains("illustrative")));
  }

  @Test
  void analysisFlagsRepeatedLegacyModelTemperaturesAndNegativeMeanUhi() {
    LocalDate date = LocalDate.of(2025, 8, 15);
    Instant time = date.atTime(14, 0).atZone(HeatCalculatorService.ZONE).toInstant();
    List<HeatCalculatorService.Site> sites =
        new ArrayList<>(
            List.of(
                new HeatCalculatorService.Site(
                    loc(1, true, 70, 10, 5, 20),
                    List.of(new TemperatureReading(1, 25.3, time, "Manual"))),
                new HeatCalculatorService.Site(
                    loc(2, true, 68, 10, 5, 20),
                    List.of(new TemperatureReading(2, 25.3, time, "Manual")))));
    for (int id = 3; id <= 5; id++)
      sites.add(
          new HeatCalculatorService.Site(
              loc(id, false, 20, 50, 15, 60),
              List.of(
                  new TemperatureReading(id, 24.3, time, "Manual"),
                  new TemperatureReading(id, 24.3, time.plusSeconds(1), "Open-Meteo API"))));

    var analysis =
        HeatCalculatorService.analyze(
            sites, date, HeatCalculatorService.Slot.Afternoon, time.plusSeconds(1));

    assertTrue(analysis.meanUhi() < 0);
    assertTrue(analysis.spatialWarnings().stream().anyMatch(w -> w.contains("legacy Open-Meteo")));
    assertTrue(analysis.spatialWarnings().stream().anyMatch(w -> w.contains("cooler than")));
  }

  @Test
  void nonPositiveUhiHasNoPriorityHeatContribution() {
    assertEquals(0, HeatCalculatorService.uhiContribution(-0.9));
    assertEquals(0, HeatCalculatorService.uhiContribution(0));
    assertEquals(
        HeatCalculatorService.priorityWeights().uhi() * 50,
        HeatCalculatorService.uhiContribution(5),
        1e-9);
  }

  @Test
  void priorityRoundsBeforeTier() {
    assertEquals(25, HeatCalculatorService.roundedPriority(25.49));
    assertEquals("Maintain Current Conditions", HeatCalculatorService.tier(25));
    assertEquals("Moderate Improvements", HeatCalculatorService.tier(26));
    assertEquals("High Priority Improvements", HeatCalculatorService.tier(51));
    assertEquals("Urgent Improvements", HeatCalculatorService.tier(76));
  }

  @Test
  void referenceSitesHaveEqualWeight() {
    LocalDate d = LocalDate.of(2025, 8, 15);
    Instant t = d.atTime(14, 0).atZone(HeatCalculatorService.ZONE).toInstant();
    var s1 =
        new HeatCalculatorService.Site(
            loc(1, true, 50, 20, 10, 10), List.of(new TemperatureReading(1, 20, t, "Manual")));
    var s2 =
        new HeatCalculatorService.Site(
            loc(2, true, 50, 20, 10, 10), List.of(new TemperatureReading(2, 30, t, "Manual")));
    var target =
        new HeatCalculatorService.Site(
            loc(3, false, 50, 20, 10, 10), List.of(new TemperatureReading(3, 29, t, "Manual")));
    var a =
        HeatCalculatorService.analyze(
            List.of(s1, s2, target), d, HeatCalculatorService.Slot.Afternoon, t.plusSeconds(1));
    assertEquals(25, a.baseline());
    assertEquals(4, target == null ? 0 : a.sites().get(2).uhi());
  }

  @Test
  void oneTwoAndThreeReferenceSitesAreNeverScoredAgainstTheirOwnBaseline() {
    LocalDate date = LocalDate.of(2025, 8, 15);
    Instant time = date.atTime(14, 0).atZone(HeatCalculatorService.ZONE).toInstant();
    for (int referenceCount = 1; referenceCount <= 3; referenceCount++) {
      List<HeatCalculatorService.Site> sites = new ArrayList<>();
      for (int index = 1; index <= referenceCount; index++) {
        sites.add(
            new HeatCalculatorService.Site(
                loc(index, true, 50, 20, 10, 10),
                List.of(new TemperatureReading(index, 20 + index * 5, time, "Manual"))));
      }
      sites.add(
          new HeatCalculatorService.Site(
              loc(10, false, 50, 20, 10, 10),
              List.of(new TemperatureReading(10, 35, time, "Manual"))));

      var analysis =
          HeatCalculatorService.analyze(
              sites, date, HeatCalculatorService.Slot.Afternoon, time.plusSeconds(1));

      for (int index = 0; index < referenceCount; index++) {
        var result = analysis.sites().get(index);
        assertNull(result.uhi(), "reference count=" + referenceCount);
        assertNull(result.priority(), "reference count=" + referenceCount);
        assertEquals("Reference (baseline)", result.zone(), "reference count=" + referenceCount);
      }
    }
  }

  @Test
  void unavailableBaselineDoesNotSubstituteZero() {
    var site = new HeatCalculatorService.Site(loc(4, false, 10, 60, 20, 40), List.of());
    var a =
        HeatCalculatorService.analyze(
            List.of(site),
            LocalDate.of(2025, 8, 15),
            HeatCalculatorService.Slot.Afternoon,
            Instant.parse("2025-08-15T13:00:00Z"));
    assertNull(a.baseline());
    assertNull(a.sites().get(0).uhi());
    assertEquals("Unavailable", a.sites().get(0).tier());
  }

  @Test
  void referenceFromAnotherObservationPeriodIsNotUsedAsFallback() {
    LocalDate d = LocalDate.of(2025, 8, 15);
    Instant old = d.minusDays(1).atTime(22, 0).atZone(HeatCalculatorService.ZONE).toInstant(),
        future = d.plusDays(1).atStartOfDay(HeatCalculatorService.ZONE).toInstant();
    var ref =
        new HeatCalculatorService.Site(
            loc(1, true, 60, 20, 10, 10),
            List.of(
                new TemperatureReading(1, 24, old, "Manual"),
                new TemperatureReading(1, 10, future, "Manual")));
    var a =
        HeatCalculatorService.analyze(
            List.of(ref),
            d,
            HeatCalculatorService.Slot.Afternoon,
            d.atTime(15, 0).atZone(HeatCalculatorService.ZONE).toInstant());
    assertNull(a.baseline());
    assertInstanceOf(BaselineResult.Unavailable.class, a.baselineResult());
  }

  @Test
  void referenceOutsideToleranceIsUnavailableAndWarned() {
    LocalDate date = LocalDate.of(2025, 8, 15);
    Instant old = date.minusDays(2).atTime(14, 0).atZone(HeatCalculatorService.ZONE).toInstant();
    Instant now = date.atTime(15, 0).atZone(HeatCalculatorService.ZONE).toInstant();
    var reference =
        new HeatCalculatorService.Site(
            loc(1, true, 60, 20, 10, 10), List.of(new TemperatureReading(1, 24, old, "Manual")));
    var site =
        new HeatCalculatorService.Site(
            loc(2, false, 10, 60, 20, 80),
            List.of(
                new TemperatureReading(
                    2,
                    29,
                    date.atTime(14, 0).atZone(HeatCalculatorService.ZONE).toInstant(),
                    "Manual")));
    var analysis =
        HeatCalculatorService.analyze(
            List.of(reference, site), date, HeatCalculatorService.Slot.Afternoon, now);
    assertNull(analysis.baseline());
    assertNull(analysis.sites().get(1).uhi());
    assertTrue(analysis.spatialWarnings().stream().anyMatch(w -> w.contains("within 30 minutes")));
  }

  @Test
  void invalidLandUseBudgetRejected() {
    Location l = loc(1, false, 60, 30, 20, 50);
    assertThrows(IllegalArgumentException.class, l::validate);
  }

  @Test
  void locationAllowsDecimalSplitAtOneHundredAndNormalizesCodes() {
    Location location =
        new Location(1, " L1 ", "Site", 12, 77, "Residential", false, 0.15, 64.15, 35.7, 60);
    location.validate();
    assertEquals("L1", location.code());
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new Location(2, "L2", "Invalid", 12, 77, "Commercial", true, 10, 50, 20, 60)
                .validate());
  }
}
