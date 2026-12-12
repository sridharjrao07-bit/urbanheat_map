package com.uhims.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.uhims.model.HeatAnalysisResult;
import com.uhims.model.Location;
import com.uhims.model.TemperatureReading;
import com.uhims.service.HeatCalculatorService;
import java.lang.reflect.Method;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ApiControllerTest {

  private final ApiController controller = new ApiController(null);

  @Test
  void citySummaryReturnsLandsatProvenance() {
    CitySummaryDto s = controller.citySummary();
    assertEquals("LC09_L2SP_144051_20240505_02_T1", s.sceneId());
    assertEquals("2024-05-05", s.date());
    assertEquals(243, s.wardCount());
    assertEquals(0.386, s.models().get("gradientBoosting").r2(), 1e-6);
    assertEquals(2.400, s.models().get("gradientBoosting").rmseC(), 1e-6);
    assertNotNull(s.configUrl());
    assertTrue(s.caveats().stream().anyMatch(c -> c.contains("not field measurements")));
  }

  @Test
  void siteDtoClassifiesProvenanceFromSelectedSlotReadings() throws Exception {
    LocalDate date = LocalDate.of(2026, 12, 7);
    Location location =
        new Location(
            33L, "OA6975", "Silk Board", 12.9173, 77.6228, "Commercial", false, 47, 22, 26, 29);
    TemperatureReading reading =
        new TemperatureReading(33L, 29.5, Instant.parse("2026-12-07T08:30:00Z"), "CSV");
    HeatCalculatorService.Site site = new HeatCalculatorService.Site(location, List.of(reading));
    HeatAnalysisResult result =
        new HeatAnalysisResult(location, 29.5, null, null, 0, "Watch", "Moderate");
    HeatCalculatorService.Analysis analysis =
        new HeatCalculatorService.Analysis(
            date, List.of(result), null, null, 0, 0, null, null, null, List.of(), List.of());
    Method method =
        ApiController.class.getDeclaredMethod(
            "siteDto",
            Location.class,
            HeatAnalysisResult.class,
            HeatCalculatorService.Analysis.class,
            Map.class,
            HeatCalculatorService.Slot.class,
            List.class);
    method.setAccessible(true);

    SiteDto dto =
        (SiteDto)
            method.invoke(
                controller,
                location,
                result,
                analysis,
                Map.of(),
                HeatCalculatorService.Slot.Afternoon,
                List.of(site));

    assertEquals("MEASURED", dto.provenance());
  }

  @SuppressWarnings("unchecked")
  private Object invokePrivate(String name, Object... args) throws Exception {
    Class<?>[] types =
        java.util.Arrays.stream(args)
            .map(a -> (a instanceof java.util.List ? java.util.List.class : a.getClass()))
            .toArray(Class<?>[]::new);
    try {
      Method m = ApiController.class.getDeclaredMethod(name, types);
      m.setAccessible(true);
      return m.invoke(controller, args);
    } catch (NoSuchMethodException e) {
      // Retry widening wrapper types to primitives (e.g. Long -> long).
      Class<?>[] widened =
          java.util.Arrays.stream(types)
              .map(
                  t ->
                      t == Long.class
                          ? long.class
                          : t == Double.class ? double.class : t == Integer.class ? int.class : t)
              .toArray(Class<?>[]::new);
      Method m = ApiController.class.getDeclaredMethod(name, widened);
      m.setAccessible(true);
      return m.invoke(controller, args);
    }
  }

  @Test
  void wardCountFromConfigParsesConfig() throws Exception {
    String config =
        "window.CITY_SCALE_CONFIG = {\"bounds\":[[0,0],[1,1]],\"wardCount\":243,\"sites\":[]};";
    Object result = invokePrivate("wardCountFromConfig", config);
    assertEquals(243, result);
  }

  @Test
  void parseDateDefaultsAndParses() throws Exception {
    LocalDate def = LocalDate.of(2025, 1, 1);
    assertEquals(
        LocalDate.of(2025, 8, 15), invokePrivate("parseDate", "date=2025-08-15", "date", def));
    assertEquals(def, invokePrivate("parseDate", "slot=Afternoon", "date", def));
  }

  @Test
  void parseSlotDefaultsAndParses() throws Exception {
    HeatCalculatorService.Slot def = HeatCalculatorService.Slot.Afternoon;
    assertEquals(
        HeatCalculatorService.Slot.Morning,
        invokePrivate("parseSlot", "slot=Morning", "slot", def));
    assertEquals(def, invokePrivate("parseSlot", "date=2025-08-15", "slot", def));
  }

  @Test
  void invalidDateAndSlotAreRejectedInsteadOfFallingBack() {
    var dateError =
        assertThrows(
            java.lang.reflect.InvocationTargetException.class,
            () -> invokePrivate("parseDate", "date=not-a-date", "date", LocalDate.of(2025, 1, 1)));
    assertTrue(dateError.getCause() instanceof IllegalArgumentException);
    var slotError =
        assertThrows(
            java.lang.reflect.InvocationTargetException.class,
            () ->
                invokePrivate(
                    "parseSlot", "slot=Lunchtime", "slot", HeatCalculatorService.Slot.Afternoon));
    assertTrue(slotError.getCause() instanceof IllegalArgumentException);
  }

  @Test
  void siteNameFormatsNameAndCode() throws Exception {
    HeatCalculatorService.Site site =
        new HeatCalculatorService.Site(
            new com.uhims.model.Location(
                3L, "LOC003", "Majestic", 12.9767, 77.5713, "Commercial", false, 8, 60, 24, 92),
            List.of());
    List<HeatCalculatorService.Site> sites = List.of(site);
    Object result = invokePrivate("siteName", 3L, sites);
    assertEquals("Majestic (LOC003)", result);
  }

  @Test
  void overlapDtosFormatsMessages() throws Exception {
    HeatCalculatorService.GridOverlap overlap =
        new HeatCalculatorService.GridOverlap("12.976,77.571", List.of(3L, 4L));
    List<HeatCalculatorService.Site> sites =
        List.of(
            new HeatCalculatorService.Site(
                new com.uhims.model.Location(
                    3L, "LOC003", "Majestic", 12.9767, 77.5713, "Commercial", false, 8, 60, 24, 92),
                List.of()),
            new HeatCalculatorService.Site(
                new com.uhims.model.Location(
                    4L,
                    "LOC004",
                    "Commercial Street",
                    12.9831,
                    77.6090,
                    "Commercial",
                    false,
                    10,
                    63,
                    20,
                    82),
                List.of()));
    List<Object> result = (List<Object>) invokePrivate("overlapDtos", List.of(overlap), sites);
    assertEquals(1, result.size());
    GridOverlapDto dto = (GridOverlapDto) result.get(0);
    assertTrue(dto.message().contains("share Open-Meteo grid cell"), dto.message());
    assertTrue(dto.message().contains("Majestic (LOC003)"), dto.message());
    assertTrue(dto.message().contains("Commercial Street (LOC004)"), dto.message());
  }
}
