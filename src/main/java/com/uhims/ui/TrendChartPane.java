package com.uhims.ui;

import com.uhims.model.Location;
import com.uhims.service.HeatCalculatorService;
import com.uhims.service.TrendChartService;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.LineChart;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

public class TrendChartPane extends VBox {
  private final ComboBox<Location> selected = new ComboBox<>();
  private final VBox chartHolder = new VBox(8);
  private final TrendChartService chartService = new TrendChartService();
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
    selected.valueProperty().addListener((observable, oldLocation, location) -> draw());
    getChildren().addAll(new Label("Observed comparison site:"), selected, chartHolder);
  }

  public void configure(List<HeatCalculatorService.Site> input, LocalDate day) {
    sites = input;
    date = day;
    List<Location> choices =
        sites.stream()
            .filter(site -> !site.location().reference())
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
    TrendChartService.TrendData data = chartService.analyze(sites, selected.getValue().id(), date);
    if (!data.hasDirectValues() && !data.hasModelValues()) {
      Label empty =
          new Label(
              "No readings are available for "
                  + selected.getValue().name()
                  + " on "
                  + date
                  + ". Choose another date or add a direct reading in Collect readings.");
      empty.setWrapText(true);
      chartHolder.getChildren().add(empty);
      return;
    }
    CategoryAxis categoryAxis = new CategoryAxis();
    NumberAxis temperatureAxis = new NumberAxis();
    temperatureAxis.setForceZeroInRange(false);
    LineChart<String, Number> chart = new LineChart<>(categoryAxis, temperatureAxis);
    chart.setMinHeight(320);
    chart.setAnimated(false);
    chart.setCreateSymbols(true);
    chart.setLegendVisible(false);
    boolean showDirect = data.hasDirectValues();
    chart.setTitle(
        showDirect
            ? "Direct readings by slot — missing observations remain gaps"
            : "Open-Meteo model context by slot — not site-level UHI");
    chart
        .getStylesheets()
        .add(Objects.requireNonNull(getClass().getResource("/trend-chart.css")).toExternalForm());
    VBox.setVgrow(chart, Priority.ALWAYS);

    addDomainCategories(chart, data, showDirect);
    if (showDirect) {
      addContiguousSegments(chart, data.selectedDirect().asArray(), "site-series");
      addContiguousSegments(chart, data.referenceDirect().asArray(), "reference-series");
    } else {
      addContiguousSegments(chart, data.selectedModel().asArray(), "model-site-series");
      addContiguousSegments(chart, data.referenceModel().asArray(), "model-reference-series");
    }
    chartHolder.getChildren().add(chart);
    HBox legend = new HBox(18);
    if (showDirect) {
      if (data.selectedDirect().hasValues())
        legend.getChildren().add(legendItem("Selected non-reference site", Color.web("#287565")));
      if (data.referenceDirect().hasValues())
        legend
            .getChildren()
            .add(legendItem("Equal-weight reference-site mean", Color.web("#B64F38")));
    } else {
      if (data.selectedModel().hasValues())
        legend.getChildren().add(legendItem("Selected-site model context", Color.web("#718078")));
      if (data.referenceModel().hasValues())
        legend.getChildren().add(legendItem("Reference-site model context", Color.web("#725792")));
    }
    chartHolder
        .getChildren()
        .addAll(
            legend,
            showDirect
                ? new Label(
                    "Open-Meteo model values are excluded when direct readings are available.")
                : new Label(
                    "Modeled values are shown for context only; they do not establish site-level UHI."),
            new Label("Nocturnal differences are descriptive and do not establish a mechanism."));
  }

  /**
   * Split at missing slots so a line never bridges an unobserved period. Nulls never enter
   * NumberAxis.
   */
  private void addContiguousSegments(
      LineChart<String, Number> chart, Double[] values, String styleClass) {
    String[] slots = {"Morning", "Afternoon", "Night"};
    for (int segmentStart = 0; segmentStart < values.length; ) {
      while (segmentStart < values.length && values[segmentStart] == null) segmentStart++;
      if (segmentStart == values.length) break;
      int segmentEnd = segmentStart;
      while (segmentEnd + 1 < values.length && values[segmentEnd + 1] != null) segmentEnd++;
      XYChart.Series<String, Number> segment = new XYChart.Series<>();
      for (int categoryIndex = segmentStart; categoryIndex <= segmentEnd; categoryIndex++)
        segment.getData().add(new XYChart.Data<>(slots[categoryIndex], values[categoryIndex]));
      segment
          .nodeProperty()
          .addListener(
              (observable, oldNode, node) -> {
                if (node != null && !node.getStyleClass().contains(styleClass))
                  node.getStyleClass().add(styleClass);
                if (node != null) node.setStyle(lineStyle(styleClass));
              });
      for (XYChart.Data<String, Number> point : segment.getData())
        point
            .nodeProperty()
            .addListener(
                (observable, oldNode, node) -> {
                  String symbolClass = styleClass + "-symbol";
                  if (node != null && !node.getStyleClass().contains(symbolClass))
                    node.getStyleClass().add(symbolClass);
                  if (node != null) node.setStyle(symbolStyle(styleClass));
                });
      chart.getData().add(segment);
      segmentStart = segmentEnd + 1;
    }
  }

  private void addDomainCategories(
      LineChart<String, Number> chart, TrendChartService.TrendData data, boolean direct) {
    List<TrendChartService.SlotValues> slotValues =
        direct
            ? List.of(data.selectedDirect(), data.referenceDirect())
            : List.of(data.selectedModel(), data.referenceModel());
    List<Double> values =
        slotValues.stream()
            .flatMap(value -> Arrays.stream(value.asArray()))
            .filter(Objects::nonNull)
            .toList();
    if (values.isEmpty()) return;
    double minimum = Double.POSITIVE_INFINITY;
    double maximum = Double.NEGATIVE_INFINITY;
    for (double value : values) {
      minimum = Math.min(minimum, value);
      maximum = Math.max(maximum, value);
    }
    double anchor = (minimum + maximum) / 2;
    XYChart.Series<String, Number> domain = new XYChart.Series<>();
    domain.setName("domain categories");
    for (String category : List.of("Morning", "Afternoon", "Night"))
      domain.getData().add(new XYChart.Data<>(category, anchor));
    domain
        .nodeProperty()
        .addListener(
            (observable, oldNode, node) -> {
              if (node != null) node.setStyle("-fx-opacity: 0;");
            });
    for (XYChart.Data<String, Number> point : domain.getData())
      point
          .nodeProperty()
          .addListener(
              (observable, oldNode, node) -> {
                if (node != null) node.setStyle("-fx-opacity: 0;");
              });
    chart.getData().add(domain);
  }

  private String lineStyle(String series) {
    return switch (series) {
      case "site-series" -> "-fx-stroke: #287565; -fx-stroke-width: 2px;";
      case "reference-series" -> "-fx-stroke: #B64F38; -fx-stroke-width: 2px;";
      case "model-site-series" ->
          "-fx-stroke: #718078; -fx-stroke-width: 2px; -fx-stroke-dash-array: 8 5;";
      case "model-reference-series" ->
          "-fx-stroke: #725792; -fx-stroke-width: 2px; -fx-stroke-dash-array: 8 5;";
      default -> "";
    };
  }

  private String symbolStyle(String series) {
    String color =
        switch (series) {
          case "site-series" -> "#287565";
          case "reference-series" -> "#B64F38";
          case "model-site-series" -> "#718078";
          case "model-reference-series" -> "#725792";
          default -> "#777777";
        };
    return "-fx-background-color: " + color + ", white;";
  }

  private Label legendItem(String text, Color color) {
    Label label = new Label("━━  " + text);
    label.setTextFill(color);
    return label;
  }
}
