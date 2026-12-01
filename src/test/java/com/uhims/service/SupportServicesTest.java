package com.uhims.service;

import static org.junit.jupiter.api.Assertions.*;

import com.uhims.model.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SupportServicesTest {
  @Test
  void duplicateCsvRowsSkippedAfterFirst() {
    Set<String> seen = new HashSet<>();
    assertFalse(CsvImportService.isDuplicate(seen, "1/2025-08-15T08:00Z"));
    assertTrue(CsvImportService.isDuplicate(seen, "1/2025-08-15T08:00Z"));
    assertFalse(CsvImportService.isDuplicate(seen, "2/2025-08-15T08:00Z"));
  }

  @Test
  void csvImportCountsDuplicatesAndRejectsBadRows(@TempDir Path tmp) throws Exception {
    Path csv = tmp.resolve("rows.csv");
    Files.writeString(
        csv,
        "location_code,recorded_at,temperature_c\nA,2025-08-15T08:00:00+05:30,26.0\nA,2025-08-15T02:30:00Z,30.0\nUNKNOWN,2025-08-15T08:00:00+05:30,25.0\nA,not-a-timestamp,20.0\n");
    Location l = new Location(1, "A", "Site", 12, 77, "Residential", false, 20, 50, 15, 60);
    List<TemperatureReading> saved = new ArrayList<>();
    var result = new CsvImportService().importFile(csv, List.of(l), saved::add);
    assertEquals(1, result.imported());
    assertEquals(1, result.duplicates());
    assertEquals(2, result.errors().size());
    assertEquals(1, saved.size());
    assertEquals(26.0, saved.get(0).temperatureC());
  }

  @Test
  void partialWeatherResultsKeepSuccessCoverage() {
    Location l = new Location(1, "A", "A", 12, 77, "Residential", false, 20, 50, 15, 60);
    var good =
        new WeatherApiService.Result(
            l, new TemperatureReading(1, 30, java.time.Instant.now(), "Open-Meteo API"), null);
    var bad = new WeatherApiService.Result(l, null, "timeout");
    assertEquals(1, WeatherApiService.successCount(List.of(good, bad)));
  }

  @Test
  void reportsMonitoredSitesThatShareAModelGridCell() {
    Location first = new Location(1, "A", "Market", 12, 77, "Commercial", false, 10, 50, 20, 60);
    Location second =
        new Location(2, "B", "Park Edge", 12, 77, "Residential", false, 30, 40, 10, 50);
    var one = new WeatherApiService.Result(first, null, null, "12.0,77.0");
    var two = new WeatherApiService.Result(second, null, null, "12.0,77.0");
    var warnings = WeatherApiService.sharedGridWarnings(List.of(one, two));
    assertEquals(1, warnings.size());
    assertTrue(warnings.get(0).contains("Market, Park Edge"));
  }

  @Test
  void simulatorIsPureAndEnforcesOpenLandBudget() {
    Location l = new Location(1, "A", "A", 12, 77, "Residential", false, 20, 50, 20, 60);
    double before = HeatCalculatorService.priority(4, l);
    var result = new SimulatorService().simulate(l, 4, 30, 50, 40, 50);
    assertEquals(before, new SimulatorService().simulate(l, 4, 20, 0, 0, 60).scenarioScore());
    assertTrue(result.scenarioScore() < before);
    assertEquals(before, HeatCalculatorService.priority(4, l));
    assertThrows(
        IllegalArgumentException.class, () -> new SimulatorService().simulate(l, 4, 70, 0, 0, 60));
  }
}
