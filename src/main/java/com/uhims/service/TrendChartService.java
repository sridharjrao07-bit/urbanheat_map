package com.uhims.service;

import com.uhims.model.ReadingSource;
import com.uhims.model.TemperatureReading;
import java.time.LocalDate;
import java.util.List;

/** Builds day/night chart values without mixing modeled and direct readings. */
public final class TrendChartService {
  public record SlotValues(Double morning, Double afternoon, Double night) {
    public Double at(HeatCalculatorService.Slot slot) {
      return switch (slot) {
        case Morning -> morning;
        case Afternoon -> afternoon;
        case Night -> night;
      };
    }

    public boolean hasValues() {
      return morning != null || afternoon != null || night != null;
    }

    public Double[] asArray() {
      return new Double[] {morning, afternoon, night};
    }
  }

  public record TrendData(
      SlotValues selectedDirect,
      SlotValues referenceDirect,
      SlotValues selectedModel,
      SlotValues referenceModel) {
    public boolean hasDirectValues() {
      return selectedDirect.hasValues() || referenceDirect.hasValues();
    }

    public boolean hasModelValues() {
      return selectedModel.hasValues() || referenceModel.hasValues();
    }
  }

  public TrendData analyze(
      List<HeatCalculatorService.Site> sites, long selectedLocationId, LocalDate date) {
    HeatCalculatorService.Site selected =
        sites.stream()
            .filter(site -> site.location().id() == selectedLocationId)
            .findFirst()
            .orElse(null);
    List<HeatCalculatorService.Site> references =
        sites.stream().filter(site -> site.location().reference()).toList();
    return new TrendData(
        selected == null ? empty() : means(selected.readings(), date, false),
        referenceMeans(references, date, false),
        selected == null ? empty() : means(selected.readings(), date, true),
        referenceMeans(references, date, true));
  }

  private SlotValues referenceMeans(
      List<HeatCalculatorService.Site> references, LocalDate date, boolean modeled) {
    Double[] means = new Double[HeatCalculatorService.Slot.values().length];
    for (HeatCalculatorService.Slot slot : HeatCalculatorService.Slot.values()) {
      List<Double> siteMeans =
          references.stream()
              .map(site -> means(site.readings(), date, modeled).at(slot))
              .filter(value -> value != null)
              .toList();
      if (!siteMeans.isEmpty())
        means[slot.ordinal()] =
            siteMeans.stream().mapToDouble(value -> value).average().orElseThrow();
    }
    return new SlotValues(means[0], means[1], means[2]);
  }

  private SlotValues means(List<TemperatureReading> readings, LocalDate date, boolean modeled) {
    Double[] means = new Double[HeatCalculatorService.Slot.values().length];
    for (HeatCalculatorService.Slot slot : HeatCalculatorService.Slot.values()) {
      List<Double> values =
          readings.stream()
              .filter(
                  reading ->
                      HeatCalculatorService.observationDate(reading.recordedAt()).equals(date))
              .filter(
                  reading ->
                      HeatCalculatorService.Slot.at(
                              reading.recordedAt().atZone(HeatCalculatorService.ZONE).toLocalTime())
                          == slot)
              .filter(reading -> isSelectedTier(reading, modeled))
              .map(TemperatureReading::temperatureC)
              .toList();
      if (!values.isEmpty())
        means[slot.ordinal()] = values.stream().mapToDouble(value -> value).average().orElseThrow();
    }
    return new SlotValues(means[0], means[1], means[2]);
  }

  /**
   * Classifies a reading into the requested trend tier. Modeled includes only Open-Meteo context;
   * direct includes only Manual/CSV field readings. Seed/Synthetic readings are illustrative and
   * appear in neither tier.
   */
  private boolean isSelectedTier(TemperatureReading reading, boolean modeled) {
    boolean isModeled = reading.source() == ReadingSource.OPEN_METEO_API;
    boolean isMeasured =
        reading.source() == ReadingSource.MANUAL || reading.source() == ReadingSource.CSV;
    return modeled ? isModeled : isMeasured;
  }

  private SlotValues empty() {
    return new SlotValues(null, null, null);
  }
}
