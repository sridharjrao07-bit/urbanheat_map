package com.uhims.ui;

import com.uhims.model.Location;
import com.uhims.service.HeatCalculatorService;
import java.time.*;
import java.util.*;
import javafx.scene.chart.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;

public class TrendChartPane extends VBox {
  private final ComboBox<Location> selected = new ComboBox<>();
  private final VBox chartHolder = new VBox(8);
  private List<HeatCalculatorService.Site> sites = List.of();
  private LocalDate date = LocalDate.now(HeatCalculatorService.ZONE);

  public TrendChartPane() {
    setSpacing(8);
    chartHolder.setMinHeight(360);
    VBox.setVgrow(chartHolder, Priority.ALWAYS);
    selected.setConverter(
        new javafx.util.StringConverter<>() {
          @Override
          public String toString(Location location) {
            return location == null ? "" : location.name();
          }

          @Override
          public Location fromString(String text) {
            return null;
          }
        });
    selected.valueProperty().addListener((o, old, value) -> draw());
    getChildren().addAll(new Label("Observed comparison site:"), selected, chartHolder);
  }

  public void configure(List<HeatCalculatorService.Site> input, LocalDate day) {
    sites = input;
    date = day;
    List<Location> choices =
        sites.stream()
            .filter(s -> !s.location().reference())
            .map(HeatCalculatorService.Site::location)
            .toList();
    selected.getItems().setAll(choices);
    if (!choices.contains(selected.getValue()))
      selected.setValue(choices.isEmpty() ? null : choices.get(0));
    else draw();
  }

  private void draw() {
    chartHolder.getChildren().clear();
    if (selected.getValue() == null) return;
    CategoryAxis x = new CategoryAxis();
    x.getCategories().setAll("Morning", "Afternoon", "Night");
    NumberAxis y = new NumberAxis();
    y.setForceZeroInRange(false);
    LineChart<String, Number> chart = new LineChart<>(x, y);
    chart.setMinHeight(320);
    chart.setAnimated(false);
    chart.setCreateSymbols(true);
    chart.setLegendVisible(false);
    chart.setTitle("Observed readings by slot — missing observations remain gaps");
    chart
        .getStylesheets()
        .add(Objects.requireNonNull(getClass().getResource("/trend-chart.css")).toExternalForm());
    VBox.setVgrow(chart, Priority.ALWAYS);

    Double[] siteValues = new Double[3];
    Double[] referenceValues = new Double[3];
    Location choice = selected.getValue();
    for (int i = 0; i < HeatCalculatorService.Slot.values().length; i++) {
      var period = HeatCalculatorService.Slot.values()[i];
      var selectedSite =
          sites.stream().filter(s -> s.location().id() == choice.id()).findFirst().orElse(null);
      List<Double> readings =
          selectedSite == null
              ? List.of()
              : selectedSite.readings().stream()
                  .filter(
                      r ->
                          r.recordedAt()
                                  .atZone(HeatCalculatorService.ZONE)
                                  .toLocalDate()
                                  .equals(date)
                              && HeatCalculatorService.Slot.at(
                                      r.recordedAt()
                                          .atZone(HeatCalculatorService.ZONE)
                                          .toLocalTime())
                                  == period)
                  .map(r -> r.temperatureC())
                  .toList();
      if (!readings.isEmpty())
        siteValues[i] = readings.stream().mapToDouble(v -> v).average().orElseThrow();

      List<Double> referenceSiteMeans =
          sites.stream()
              .filter(s -> s.location().reference())
              .map(
                  s ->
                      s.readings().stream()
                          .filter(
                              r ->
                                  r.recordedAt()
                                          .atZone(HeatCalculatorService.ZONE)
                                          .toLocalDate()
                                          .equals(date)
                                      && HeatCalculatorService.Slot.at(
                                              r.recordedAt()
                                                  .atZone(HeatCalculatorService.ZONE)
                                                  .toLocalTime())
                                          == period)
                          .mapToDouble(r -> r.temperatureC())
                          .average()
                          .stream()
                          .boxed()
                          .findFirst()
                          .orElse(null))
              .filter(Objects::nonNull)
              .toList();
      if (!referenceSiteMeans.isEmpty())
        referenceValues[i] =
            referenceSiteMeans.stream().mapToDouble(v -> v).average().orElseThrow();
    }

    addContiguousSegments(chart, siteValues, "site-series");
    addContiguousSegments(chart, referenceValues, "reference-series");
    chartHolder.getChildren().add(chart);
    HBox legend =
        new HBox(
            18,
            legendItem("Selected non-reference site", Color.web("#F9A825")),
            legendItem("Equal-weight reference-site mean", Color.web("#EF5350")));
    chartHolder
        .getChildren()
        .addAll(
            legend,
            new Label("Nocturnal differences are descriptive and do not establish a mechanism."));
    if (Arrays.stream(siteValues).allMatch(Objects::isNull))
      chartHolder
          .getChildren()
          .add(
              1,
              new Label(
                  "No direct readings for this site and date; missing slots are left blank."));
  }

  /**
   * Split at missing slots so a line never bridges an unobserved period. Nulls never enter
   * NumberAxis.
   */
  private void addContiguousSegments(
      LineChart<String, Number> chart, Double[] values, String styleClass) {
    String[] slots = {"Morning", "Afternoon", "Night"};
    for (int i = 0; i < values.length; ) {
      while (i < values.length && values[i] == null) i++;
      if (i == values.length) break;
      int end = i;
      while (end + 1 < values.length && values[end + 1] != null) end++;
      XYChart.Series<String, Number> segment = new XYChart.Series<>();
      for (int j = i; j <= end; j++) segment.getData().add(new XYChart.Data<>(slots[j], values[j]));
      segment
          .nodeProperty()
          .addListener(
              (o, oldNode, node) -> {
                if (node != null && !node.getStyleClass().contains(styleClass))
                  node.getStyleClass().add(styleClass);
              });
      chart.getData().add(segment);
      i = end + 1;
    }
  }

  private Label legendItem(String text, Color color) {
    Label label = new Label("━━  " + text);
    label.setTextFill(color);
    return label;
  }
}
