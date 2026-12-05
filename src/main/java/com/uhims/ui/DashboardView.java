package com.uhims.ui;

import com.uhims.dao.*;
import com.uhims.model.*;
import com.uhims.service.*;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.logging.Logger;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.web.WebView;
import javafx.stage.*;
import javafx.util.Duration;

public class DashboardView {
  private static final Logger LOGGER = Logger.getLogger(DashboardView.class.getName());
  private final Stage stage;
  private final User currentUser;
  private final Label status = new Label("Loading readings…");
  private final Label activity = new Label();
  private List<HeatCalculatorService.Site> sites = List.of();
  private HeatCalculatorService.Analysis snapshot;
  private LocalDate loadedDate;
  private long loadRequestId;
  private boolean firstDataLoad = true;
  private final DatePicker date = new DatePicker(LocalDate.now(HeatCalculatorService.ZONE));
  private final ComboBox<HeatCalculatorService.Slot> slot = new ComboBox<>();
  private final TableView<HeatAnalysisResult> table = new TableView<>();
  private final WebView web = new WebView();
  private final MapViewBridge mapBridge;
  private final TrendChartPane trend = new TrendChartPane();
  private final VBox simulator =
      new VBox(10, new Label("No monitored sites are available for this date."));

  public DashboardView(Stage stage, User currentUser) {
    this.stage = stage;
    this.currentUser = currentUser;
    status.setWrapText(true);
    mapBridge = new MapViewBridge(web, status::setText);
  }

  public void show() {
    DatePickerFormat.apply(date);
    slot.getItems().setAll(HeatCalculatorService.Slot.values());
    slot.setValue(HeatCalculatorService.Slot.Afternoon);
    Button analyze = new Button("Analyze"),
        pdf = new Button("Export PDF snapshot"),
        weather = new Button("Fetch Live Temperatures"),
        reload = new Button("Reload data");
    boolean canWrite = "admin".equals(currentUser.role());
    pdf.setDisable(!canWrite);
    weather.setDisable(!canWrite);
    analyze.setOnAction(e -> analyze());
    reload.setOnAction(e -> load(true));
    pdf.setOnAction(e -> export());
    weather.setOnAction(e -> fetchWeather());
    date.setOnAction(e -> load(true));
    slot.setOnAction(e -> analyze());
    table.getColumns().add(column("Site", x -> x.location().name()));
    table.getColumns().add(column("Temperature °C", x -> fmt(x.temperatureC())));
    table.getColumns().add(column("UHI °C", x -> fmt(x.uhi())));
    table
        .getColumns()
        .add(
            column(
                "UHI contribution",
                x ->
                    x.uhi() == null
                        ? "Unavailable"
                        : fmt(HeatCalculatorService.uhiContribution(x.uhi()))));
    table
        .getColumns()
        .add(column("Zone", x -> x.location().reference() ? "Reference (baseline)" : x.zone()));
    table
        .getColumns()
        .add(
            column(
                "Priority score",
                x -> x.priority() == null ? "Unavailable" : Integer.toString(x.roundedPriority())));
    table.getColumns().add(column("Action tier", HeatAnalysisResult::tier));
    table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS);
    table
        .getSelectionModel()
        .selectedItemProperty()
        .addListener(
            (o, old, selected) -> {
              if (selected != null)
                simulator.getChildren().setAll(new SimulatorPane(selected).getChildren());
            });

    Tab priorities = new Tab("Priorities", table),
        map = new Tab("Map", web),
        dayNight = new Tab("Day vs night", trend);
    TabPane tabs =
        new TabPane(
            priorities,
            map,
            dayNight,
            new Tab("What-if", simulator),
            new Tab("Locations", new LocationManagerPane(canWrite)),
            new Tab("Collect readings", new CollectionPane(canWrite)),
            new Tab("Report history", new ReportHistoryPane()));
    tabs.getTabs().forEach(t -> t.setClosable(false));
    PauseTransition resizeMap = new PauseTransition(Duration.millis(200));
    resizeMap.setOnFinished(
        e ->
            web.getEngine()
                .executeScript("if(window.invalidateHeatMapSize) window.invalidateHeatMapSize()"));
    tabs.getSelectionModel()
        .selectedItemProperty()
        .addListener(
            (o, old, selected) -> {
              if (selected == map) resizeMap.playFromStart();
              if (selected == dayNight && !sites.isEmpty()) trend.configure(sites, date.getValue());
            });

    VBox root =
        new VBox(8, new HBox(8, date, slot, analyze, reload, weather, pdf), activity, status, tabs);
    root.setPadding(new Insets(12));
    VBox.setVgrow(tabs, Priority.ALWAYS);
    stage.setTitle("Bengaluru Urban Heat Monitor");
    stage.setScene(new Scene(root, 1100, 760));
    stage.show();
    web.getEngine()
        .load(Objects.requireNonNull(getClass().getResource("/map/map.html")).toExternalForm());
    load(true);
  }

  private TableColumn<HeatAnalysisResult, Object> column(
      String name, Function<HeatAnalysisResult, Object> value) {
    TableColumn<HeatAnalysisResult, Object> c = new TableColumn<>(name);
    c.setCellValueFactory(
        cell -> new javafx.beans.property.ReadOnlyObjectWrapper<>(value.apply(cell.getValue())));
    return c;
  }

  private void load(boolean reportActivity) {
    if (date.getValue() == null) {
      date.setValue(loadedDate == null ? LocalDate.now(HeatCalculatorService.ZONE) : loadedDate);
    }
    String analysisDateLabel =
        loadedDate == null ? "no prior analysis" : "current values are for " + loadedDate;
    status.setText("Loading readings for " + date.getValue() + "… " + analysisDateLabel + ".");
    if (reportActivity) notice("Loading readings…");
    boolean initializeDate = firstDataLoad;
    LocalDate requestedDate = date.getValue();
    long requestId = ++loadRequestId;
    PauseTransition slowConnection = new PauseTransition(Duration.millis(1800));
    slowConnection.setOnFinished(
        event -> {
          if (requestId == loadRequestId)
            status.setText(
                "Supabase is slow; "
                    + (loadedDate == null
                        ? "waiting for the first readings."
                        : "existing analysis for " + loadedDate + " remains visible."));
        });
    slowConnection.play();
    UiExecutor.execute(
        () -> {
          try {
            ReadingDAO dao = new ReadingDAO();
            LocalDate latest = dao.latestDate();
            LocalDate selectedDate = initializeDate && latest != null ? latest : requestedDate;
            List<HeatCalculatorService.Site> loadedSites = dao.allSites(selectedDate);
            Platform.runLater(
                () -> {
                  if (requestId != loadRequestId) return;
                  slowConnection.stop();
                  firstDataLoad = false;
                  if (initializeDate && latest != null && !latest.equals(date.getValue())) {
                    date.setOnAction(null);
                    date.setValue(latest);
                    date.setOnAction(action -> load(true));
                  }
                  sites = loadedSites;
                  loadedDate = selectedDate;
                  analyze();
                  if (reportActivity) notice("Reloaded readings for " + selectedDate + ".");
                });
          } catch (Exception e) {
            LOGGER.log(Level.WARNING, "Unable to reload dashboard readings", e);
            Platform.runLater(
                () -> {
                  if (requestId != loadRequestId) return;
                  slowConnection.stop();
                  if (loadedDate != null) {
                    date.setOnAction(null);
                    date.setValue(loadedDate);
                    date.setOnAction(action -> load(true));
                  } else {
                    sites = List.of();
                    snapshot = null;
                    table.getItems().clear();
                  }
                  status.setText(
                      loadedDate == null
                          ? "Supabase is unavailable; no offline readings are cached. Check the Session Pooler connection and try again."
                          : "Working offline. Showing the last loaded analysis for "
                              + loadedDate
                              + ". Reloading and data entry require Supabase access.");
                  if (reportActivity)
                    notice("Reload failed. Check the database connection and application log.");
                });
          }
        });
  }

  private void analyze() {
    if (date.getValue() == null) {
      date.setValue(loadedDate == null ? LocalDate.now(HeatCalculatorService.ZONE) : loadedDate);
      return;
    }
    if (sites.isEmpty()) {
      status.setText("No database readings loaded.");
      return;
    }
    snapshot =
        HeatCalculatorService.analyze(
            sites,
            loadedDate == null ? date.getValue() : loadedDate,
            slot.getValue(),
            Instant.now());
    HeatAnalysisResult previouslySelected = table.getSelectionModel().getSelectedItem();
    Long previousId = previouslySelected == null ? null : previouslySelected.location().id();
    table.getItems().setAll(snapshot.sites());
    status.setText(
        "Analysis for "
            + snapshot.analyzedDate()
            + " | Baseline: "
            + snapshot.baselineResult().displayText()
            + " | Coverage "
            + snapshot.coverage()
            + "/"
            + snapshot.eligibleSites()
            + " monitored non-reference sites | monitored-site mean "
            + fmt(snapshot.meanTemperature())
            + " °C (not Bengaluru average)"
            + " | mean UHI "
            + fmt(snapshot.meanUhi())
            + " °C | hottest "
            + (snapshot.hottest() == null ? "Unavailable" : snapshot.hottest().location().name())
            + " | sources: "
            + (snapshot.dataSources().isEmpty()
                ? "Unavailable"
                : String.join(", ", snapshot.dataSources()))
            + (snapshot.dataSources().stream()
                    .anyMatch(
                        source ->
                            source.equals(ReadingSource.SEED.label())
                                || source.equals(ReadingSource.SYNTHETIC.label()))
                ? " (illustrative examples; not measurements)"
                : "")
            + (snapshot.spatialWarnings().isEmpty()
                ? ""
                : " | data-quality warning: " + String.join(" ", snapshot.spatialWarnings())));
    mapBridge.render(snapshot.sites());
    trend.configure(sites, snapshot.analyzedDate());
    HeatAnalysisResult toSelect =
        previousId == null
            ? null
            : snapshot.sites().stream()
                .filter(x -> x.location().id() == previousId)
                .findFirst()
                .orElse(null);
    if (toSelect == null)
      toSelect =
          snapshot.sites().stream().filter(x -> !x.location().reference()).findFirst().orElse(null);
    if (toSelect != null) table.getSelectionModel().select(toSelect);
  }

  private void notice(String message) {
    activity.setText(LocalTime.now(HeatCalculatorService.ZONE).withNano(0) + "  " + message);
  }

  private String fmt(Double value) {
    return value == null ? "Unavailable" : String.format(Locale.ROOT, "%.2f", value);
  }

  private void export() {
    if (snapshot == null) return;
    FileChooser fc = new FileChooser();
    var snap = snapshot;
    fc.setInitialFileName("urban-heat-" + snap.analyzedDate() + "-" + slot.getValue() + ".pdf");
    var file = fc.showSaveDialog(stage);
    if (file == null) return;
    var day = snap.analyzedDate();
    var selectedSlot = slot.getValue();
    status.setText("Writing PDF and report history…");
    UiExecutor.execute(
        () -> {
          try {
            new PdfReportService().export(Path.of(file.toURI()), day, selectedSlot, snap);
            new ReportDAO().save(day, selectedSlot, snap, "Exported PDF snapshot");
            Platform.runLater(
                () -> status.setText("PDF exported and matching snapshot metadata saved."));
          } catch (Exception e) {
            LOGGER.log(Level.WARNING, "Unable to export PDF report", e);
            Platform.runLater(() -> notice("PDF export failed. Check the application log."));
          }
        });
  }

  private void fetchWeather() {
    notice("Fetching Open-Meteo readings…");
    UiExecutor.execute(
        () -> {
          List<String> failures = new ArrayList<>();
          try {
            List<WeatherApiService.Result> fetched =
                new WeatherApiService().fetch(new LocationDAO().all());
            List<com.uhims.model.TemperatureReading> readings =
                fetched.stream()
                    .filter(result -> result.reading() != null)
                    .map(WeatherApiService.Result::reading)
                    .toList();
            fetched.stream()
                .filter(result -> result.reading() == null)
                .forEach(result -> failures.add(result.location().name() + ": " + result.error()));
            int successes = new ReadingDAO().addAll(readings);
            int count = successes;
            List<String> gridWarnings = WeatherApiService.sharedGridWarnings(fetched);
            var latestReading =
                readings.stream()
                    .max(java.util.Comparator.comparing(TemperatureReading::recordedAt))
                    .orElse(null);
            Platform.runLater(
                () -> {
                  if (latestReading != null) {
                    var local = latestReading.recordedAt().atZone(HeatCalculatorService.ZONE);
                    date.setValue(
                        HeatCalculatorService.observationDate(latestReading.recordedAt()));
                    slot.setValue(HeatCalculatorService.Slot.at(local.toLocalTime()));
                  }
                  String warning =
                      gridWarnings.isEmpty()
                          ? ""
                          : " Shared model cells: " + String.join(" ", gridWarnings);
                  notice(
                      "Open-Meteo readings fetched: "
                          + readings.size()
                          + "; newly inserted: "
                          + count
                          + "; failures: "
                          + (failures.isEmpty() ? "0" : String.join("; ", failures))
                          + warning);
                  load(false);
                });
          } catch (Exception e) {
            LOGGER.log(Level.WARNING, "Unable to fetch or save Open-Meteo readings", e);
            Platform.runLater(
                () ->
                    notice(
                        "Weather fetch or save failed. Check the network and database connection."));
          }
        });
  }
}
