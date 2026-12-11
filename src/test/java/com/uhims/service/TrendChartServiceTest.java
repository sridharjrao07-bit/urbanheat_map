package com.uhims.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.uhims.model.Location;
import com.uhims.model.TemperatureReading;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class TrendChartServiceTest {
  @Test
  void selectionAndDateChangesProduceNewDirectAndModeledSeries() {
    LocalDate date = LocalDate.of(2025, 8, 15);
    Instant morning = at(date, LocalTime.of(8, 0));
    Instant afternoon = at(date, LocalTime.of(14, 0));
    Instant overnight = at(date.plusDays(1), LocalTime.of(2, 0));
    var selected =
        new HeatCalculatorService.Site(
            location(1, false),
            List.of(
                new TemperatureReading(1, 22, morning, "Manual"),
                new TemperatureReading(1, 28, afternoon, "Open-Meteo API"),
                new TemperatureReading(1, 20, overnight, "Manual"),
                new TemperatureReading(1, 25, at(date.plusDays(1), LocalTime.of(8, 0)), "Manual")));
    var referenceOne =
        new HeatCalculatorService.Site(
            location(2, true),
            List.of(
                new TemperatureReading(2, 20, morning, "Manual"),
                new TemperatureReading(2, 26, afternoon, "Open-Meteo API")));
    var referenceTwo =
        new HeatCalculatorService.Site(
            location(3, true),
            List.of(
                new TemperatureReading(3, 24, morning, "Manual"),
                new TemperatureReading(3, 30, afternoon, "Open-Meteo API")));
    var sites = List.of(selected, referenceOne, referenceTwo);
    var charts = new TrendChartService();

    var firstDate = charts.analyze(sites, 1, date);
    var otherSite = charts.analyze(sites, 2, date);
    var nextDate = charts.analyze(sites, 1, date.plusDays(1));

    assertEquals(22, firstDate.selectedDirect().morning());
    assertEquals(20, firstDate.selectedDirect().night());
    assertEquals(22, firstDate.referenceDirect().morning());
    assertNull(firstDate.selectedDirect().afternoon());
    assertEquals(28, firstDate.selectedModel().afternoon());
    assertEquals(28, firstDate.referenceModel().afternoon());
    assertEquals(20, otherSite.selectedDirect().morning());
    assertEquals(25, nextDate.selectedDirect().morning());
  }

  @Test
  void seedAndSyntheticReadingsAreExcludedFromBothDirectAndModeledTiers() {
    LocalDate date = LocalDate.of(2025, 8, 15);
    Instant morning = at(date, LocalTime.of(8, 0));
    Instant afternoon = at(date, LocalTime.of(14, 0));
    var selected =
        new HeatCalculatorService.Site(
            location(1, false),
            List.of(
                new TemperatureReading(1, 22, morning, "Manual"),
                new TemperatureReading(1, 30, afternoon, "Seed"),
                new TemperatureReading(1, 31, afternoon, "Synthetic")));
    var sites = List.of(selected);
    var charts = new TrendChartService();

    var result = charts.analyze(sites, 1, date);
    // Seed/Synthetic are illustrative: excluded from both direct and modeled tiers.
    assertEquals(22, result.selectedDirect().morning());
    assertNull(result.selectedDirect().afternoon());
    assertNull(result.selectedModel().morning());
    assertNull(result.selectedModel().afternoon());
  }

  private Instant at(LocalDate date, LocalTime time) {
    return date.atTime(time).atZone(HeatCalculatorService.ZONE).toInstant();
  }

  private Location location(long id, boolean reference) {
    return new Location(
        id,
        "L" + id,
        "Site " + id,
        12,
        77,
        reference ? "Green/Reference" : "Residential",
        reference,
        25,
        40,
        10,
        50);
  }
}
