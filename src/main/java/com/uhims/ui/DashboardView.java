package com.uhims.ui;

import com.uhims.dao.ConnectionProvider;
import com.uhims.dao.LocationDAO;
import com.uhims.dao.ReadingDAO;
import com.uhims.dao.ReportDAO;
import com.uhims.dao.UserDAO;
import com.uhims.model.HeatAnalysisResult;
import com.uhims.model.ReadingSource;
import com.uhims.model.TemperatureReading;
import com.uhims.model.User;
import com.uhims.service.AuthService;
import com.uhims.service.HeatCalculatorService;
import com.uhims.service.PdfReportService;
import com.uhims.service.WeatherApiService;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.logging.Logger;
import javafx.animation.FadeTransition;
import javafx.animation.ParallelTransition;
import javafx.animation.PauseTransition;
import javafx.animation.TranslateTransition;
import javafx.application.Platform;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.Separator;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.web.WebView;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.util.Duration;

public class DashboardView {
  private static final Logger LOGGER = Logger.getLogger(DashboardView.class.getName());
  private final Stage stage;
  private final User currentUser;
  private final ReadingDAO readingDAO;
  private final AuthService auth = new AuthService(new UserDAO());
  private final Label status = new Label("Loading readings…");
  private final Label activity = new Label();
  private final Label coverageValue = new Label("—");
  private final Label meanUhiValue = new Label("—");
  private final Label hottestValue = new Label("—");
  private final Label baselineValue = new Label("—");
  private final Label baselineHeading = new Label("PAIRED GREEN BASELINE");
  private final Label baselineCaption = new Label("mean of green readings paired to urban sites");
  private final HeatSignalDial heatSignalDial = new HeatSignalDial();
  private final List<ParallelTransition> metricAnimations = new ArrayList<>();
  private final List<VBox> metricCards = new ArrayList<>();
  private List<HeatCalculatorService.Site> sites = List.of();
  private final Map<Long, String> provenanceBySite = new HashMap<>();
  private HeatCalculatorService.Analysis snapshot;
  private boolean suppressMapSync = false;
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
    this.readingDAO = new ReadingDAO(ConnectionProvider.forRole(currentUser.role()));
    status.setWrapText(true);
    mapBridge =
        new MapViewBridge(
            web,
            status::setText,
            readingDAO,
            this::handleMapSiteSelected,
            this::handleMapWardHovered);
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
    analyze.setOnAction(event -> analyze());
    reload.setOnAction(event -> load(true));
    pdf.setOnAction(event -> export());
    weather.setOnAction(event -> fetchWeather());
    date.setOnAction(event -> load(true));
    slot.setOnAction(event -> analyze());
    table.getColumns().add(column("Site", result -> result.location().name()));
    table.getColumns().add(numeric(column("Temperature °C", result -> fmt(result.temperatureC()))));
    table.getColumns().add(numeric(column("UHI °C", result -> fmt(result.uhi()))));
    table
        .getColumns()
        .add(
            numeric(
                column(
                    "UHI contribution",
                    result ->
                        result.uhi() == null
                            ? "Unavailable"
                            : fmt(HeatCalculatorService.uhiContribution(result.uhi())))));
    TableColumn<HeatAnalysisResult, Object> zoneColumn =
        column(
            "Zone",
            result -> result.location().reference() ? "Reference (baseline)" : result.zone());
    zoneColumn.setCellFactory(ignored -> new ZoneBadgeCell());
    table.getColumns().add(zoneColumn);
    TableColumn<HeatAnalysisResult, Object> provenanceColumn =
        column("Provenance", result -> provenanceBySite.getOrDefault(result.location().id(), "—"));
    provenanceColumn.setCellFactory(ignored -> new ProvenanceBadgeCell());
    table.getColumns().add(provenanceColumn);
    table
        .getColumns()
        .add(
            numeric(
                column(
                    "Priority score",
                    result ->
                        result.priority() == null
                            ? "Unavailable"
                            : Integer.toString(result.roundedPriority()))));
    table.getColumns().add(column("Action tier", HeatAnalysisResult::tier));
    table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS);
    table.setPlaceholder(
        Theme.style(new Label("No analysis yet. Load readings or pick another date."), "muted"));
    table
        .getSelectionModel()
        .selectedItemProperty()
        .addListener(
            (observable, oldItem, selected) -> {
              if (selected == null) return;
              if (!suppressMapSync) {
                mapBridge.panToSite(
                    selected.location().id(),
                    selected.location().latitude(),
                    selected.location().longitude());
              }
              suppressMapSync = false;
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
            new Tab("Locations", Theme.style(new LocationManagerPane(currentUser), "content-pane")),
            new Tab(
                "Collect readings", Theme.style(new CollectionPane(currentUser), "content-pane")),
            new Tab("Report history", Theme.style(new ReportHistoryPane(), "content-pane")));
    Theme.style(trend, "content-pane");
    Theme.style(simulator, "content-pane");
    tabs.getTabs().forEach(tab -> tab.setClosable(false));
    PauseTransition resizeMap = new PauseTransition(Duration.millis(200));
    resizeMap.setOnFinished(
        event ->
            web.getEngine()
                .executeScript("if(window.invalidateHeatMapSize) window.invalidateHeatMapSize()"));
    tabs.getSelectionModel()
        .selectedItemProperty()
        .addListener(
            (observable, oldTab, selectedTab) -> {
              if (selectedTab == map) resizeMap.playFromStart();
              if (selectedTab == dayNight && !sites.isEmpty())
                trend.configure(sites, date.getValue());
            });

    Theme.style(analyze, "primary");
    Theme.style(weather, "accent");
    Label dateLabel = Theme.style(new Label("Date"), "field-label");
    dateLabel.setLabelFor(date);
    Label slotLabel = Theme.style(new Label("Time slot"), "field-label");
    slotLabel.setLabelFor(slot);
    FlowPane controls =
        new FlowPane(
            10,
            8,
            dateLabel,
            date,
            slotLabel,
            slot,
            analyze,
            reload,
            new Separator(Orientation.VERTICAL),
            weather,
            pdf);
    controls.setAlignment(Pos.CENTER_LEFT);
    if (!canWrite) {
      Label readOnlyHint =
          Theme.style(new Label("Live fetch and PDF export need an admin account."), "muted");
      controls.getChildren().add(readOnlyHint);
    }
    HBox activityRow = new HBox(activity);
    activityRow.setAlignment(Pos.CENTER_RIGHT);
    VBox toolbar = Theme.style(new VBox(8, controls, activityRow), "toolbar-strip");

    Region headerSpacer = new Region();
    HBox.setHgrow(headerSpacer, Priority.ALWAYS);
    Label userChip =
        Theme.style(
            new Label(currentUser.username() + "  ·  " + (canWrite ? "Admin" : "Read-only")),
            "chip");
    if (!canWrite) userChip.getStyleClass().add("read-only");
    HBox header =
        Theme.style(
            new HBox(
                12,
                new VBox(
                    2,
                    Theme.style(new Label("FIELD ATLAS  /  BENGALURU"), "eyebrow"),
                    Theme.style(new Label("Urban Heat Monitor"), "app-title")),
                headerSpacer,
                userChip),
            "app-header");
    header.setAlignment(Pos.CENTER_LEFT);

    Theme.style(activity, "activity");
    Theme.style(status, "status-banner");
    status.setMaxWidth(Double.MAX_VALUE);
    FlowPane metrics =
        Theme.style(
            new FlowPane(
                12,
                12,
                metricCard("SITE COVERAGE", coverageValue, "measured sites in scope", "mint"),
                heatMetricCard(),
                metricCard("WARMEST SITE", hottestValue, "highest monitored reading", "sun"),
                metricCard(baselineHeading, baselineValue, baselineCaption, "blue")),
            "metric-row");
    VBox body = Theme.style(new VBox(12, status, metrics, tabs), "dashboard-body");
    VBox.setVgrow(tabs, Priority.ALWAYS);
    VBox root = new VBox(header, Theme.style(new Region(), "thermal-scale"), toolbar, body);
    VBox.setVgrow(body, Priority.ALWAYS);
    stage.setTitle("Bengaluru Urban Heat Monitor");
    stage.setScene(Theme.apply(new Scene(root, 1180, 800)));
    stage.show();
    web.getEngine()
        .load(Objects.requireNonNull(getClass().getResource("/map/map.html")).toExternalForm());
    load(true);
  }

  private VBox heatMetricCard() {
    Label title = Theme.style(new Label("MEAN SITE UHI"), "metric-label");
    Theme.style(meanUhiValue, "metric-value");
    Label detail =
        Theme.style(new Label("vs matched green baseline · dial caps at 10 °C"), "metric-caption");
    detail.setWrapText(true);
    VBox readout = new VBox(8, meanUhiValue, detail);
    HBox.setHgrow(readout, Priority.ALWAYS);
    HBox signal = new HBox(8, readout, heatSignalDial);
    signal.setAlignment(Pos.CENTER_LEFT);
    VBox card = Theme.style(new VBox(6, title, signal), "metric-card", "heat");
    card.setMinWidth(220);
    card.setPrefWidth(260);
    card.setMaxWidth(300);
    metricCards.add(card);
    return card;
  }

  private VBox metricCard(String heading, Label value, String caption, String accent) {
    Label title = Theme.style(new Label(heading), "metric-label");
    Label detail = Theme.style(new Label(caption), "metric-caption");
    return metricCard(title, value, detail, accent);
  }

  private VBox metricCard(Label title, Label value, Label detail, String accent) {
    Theme.style(title, "metric-label");
    Theme.style(value, "metric-value");
    Theme.style(detail, "metric-caption");
    detail.setWrapText(true);
    value.setWrapText(true);
    VBox card = Theme.style(new VBox(8, title, value, detail), "metric-card", accent);
    card.setMinWidth(220);
    card.setPrefWidth(260);
    card.setMaxWidth(300);
    metricCards.add(card);
    return card;
  }

  private void animateMetrics() {
    metricAnimations.forEach(ParallelTransition::stop);
    metricAnimations.clear();
    for (int index = 0; index < metricCards.size(); index++) {
      var card = metricCards.get(index);
      FadeTransition fade = new FadeTransition(Duration.millis(260), card);
      fade.setFromValue(0.55);
      fade.setToValue(1);
      fade.setDelay(Duration.millis(index * 55));
      TranslateTransition rise = new TranslateTransition(Duration.millis(260), card);
      rise.setFromY(7);
      rise.setToY(0);
      rise.setDelay(Duration.millis(index * 55));
      ParallelTransition animation = new ParallelTransition(fade, rise);
      metricAnimations.add(animation);
      animation.playFromStart();
    }
  }

  private TableColumn<HeatAnalysisResult, Object> column(
      String name, Function<HeatAnalysisResult, Object> value) {
    TableColumn<HeatAnalysisResult, Object> tableColumn = new TableColumn<>(name);
    tableColumn.setCellValueFactory(
        cell -> new javafx.beans.property.ReadOnlyObjectWrapper<>(value.apply(cell.getValue())));
    return tableColumn;
  }

  private static <T> TableColumn<HeatAnalysisResult, T> numeric(
      TableColumn<HeatAnalysisResult, T> tableColumn) {
    tableColumn.getStyleClass().add("numeric");
    tableColumn.setCellFactory(
        ignored -> {
          TableCell<HeatAnalysisResult, T> cell =
              new TableCell<>() {
                @Override
                protected void updateItem(T item, boolean empty) {
                  super.updateItem(item, empty);
                  setText(empty || item == null ? null : item.toString());
                }
              };
          cell.getStyleClass().add("numeric");
          return cell;
        });
    return tableColumn;
  }

  private static final class ZoneBadgeCell extends TableCell<HeatAnalysisResult, Object> {
    private final Label badge = Theme.style(new Label(), "zone-badge");

    @Override
    protected void updateItem(Object item, boolean empty) {
      super.updateItem(item, empty);
      setText(null);
      if (empty || item == null) {
        setGraphic(null);
        return;
      }
      String zone = item.toString();
      badge.setText(zone);
      badge.getStyleClass().setAll("label", "zone-badge", Theme.zoneStyleClass(zone));
      setGraphic(badge);
    }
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
                "Database connection is slow; "
                    + (loadedDate == null
                        ? "waiting for the first readings."
                        : "existing analysis for " + loadedDate + " remains visible."));
        });
    slowConnection.play();
    UiExecutor.execute(
        () -> {
          try {
            ReadingDAO dao = readingDAO;
            LocalDate latest = dao.latestDate();
            LocalDate selectedDate = initializeDate && latest != null ? latest : requestedDate;
            List<HeatCalculatorService.Site> loadedSites = dao.allSites(selectedDate);
            Platform.runLater(
                () -> {
                  if (requestId != loadRequestId) return;
                  slowConnection.stop();
                  try {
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
                  } catch (RuntimeException exception) {
                    reportLoadRuntimeFailure(slowConnection, requestId, reportActivity, exception);
                  }
                });
          } catch (java.sql.SQLException exception) {
            LOGGER.log(Level.WARNING, "Unable to reload dashboard readings", exception);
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
                          ? "Database is unavailable; no offline readings are cached. Check the connection settings and try again."
                          : "Working offline. Showing the last loaded analysis for "
                              + loadedDate
                              + ". Reloading and data entry require a database connection.");
                  if (reportActivity)
                    notice("Reload failed. Check the database connection and application log.");
                });
          } catch (RuntimeException exception) {
            Platform.runLater(
                () ->
                    reportLoadRuntimeFailure(slowConnection, requestId, reportActivity, exception));
          }
        });
  }

  private void reportLoadRuntimeFailure(
      PauseTransition slowConnection,
      long requestId,
      boolean reportActivity,
      RuntimeException failure) {
    if (requestId != loadRequestId) return;
    handleRuntimeFailure(
        slowConnection::stop,
        exception -> {
          LOGGER.log(
              Level.SEVERE, "Unexpected runtime failure while reloading dashboard", exception);
          status.setText(
              "Dashboard reload failed unexpectedly. Existing analysis remains available.");
          if (reportActivity) notice("Reload failed unexpectedly. Check the application log.");
        },
        failure);
  }

  static void handleRuntimeFailure(
      Runnable stopTimer, Consumer<RuntimeException> reportFailure, RuntimeException failure) {
    stopTimer.run();
    reportFailure.accept(failure);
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
    BaselineMetricCopy baselineCopy = baselineMetricCopy(snapshot);
    baselineHeading.setText(baselineCopy.heading());
    baselineCaption.setText(baselineCopy.caption());
    coverageValue.setText(snapshot.coverage() + " / " + snapshot.eligibleSites());
    meanUhiValue.setText(
        snapshot.meanUhi() == null ? "Unavailable" : fmt(snapshot.meanUhi()) + " °C");
    heatSignalDial.setValue(snapshot.meanUhi());
    hottestValue.setText(
        snapshot.hottest() == null ? "Unavailable" : snapshot.hottest().location().name());
    baselineValue.setText(
        snapshot.baseline() == null ? "Unavailable" : fmt(snapshot.baseline()) + " °C");
    animateMetrics();
    LocalDate analysisDate = loadedDate == null ? date.getValue() : loadedDate;
    HeatCalculatorService.Slot analysisSlot = slot.getValue();
    provenanceBySite.clear();
    for (HeatCalculatorService.Site site : sites) {
      provenanceBySite.put(site.location().id(), provenanceLabel(site, analysisDate, analysisSlot));
    }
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
                .filter(result -> result.location().id() == previousId)
                .findFirst()
                .orElse(null);
    if (toSelect == null)
      toSelect =
          snapshot.sites().stream()
              .filter(result -> !result.location().reference())
              .findFirst()
              .orElse(null);
    if (toSelect != null) table.getSelectionModel().select(toSelect);
  }

  static BaselineMetricCopy baselineMetricCopy(HeatCalculatorService.Analysis analysis) {
    if (analysis.meanUhi() != null)
      return new BaselineMetricCopy(
          "PAIRED GREEN BASELINE", "mean of green readings paired to urban sites");
    if (analysis.baseline() != null)
      return new BaselineMetricCopy(
          "GREEN REFERENCE MEAN", "reference context; no urban readings to pair");
    return new BaselineMetricCopy(
        "PAIRED GREEN BASELINE", "unavailable: no time-matched green reading");
  }

  record BaselineMetricCopy(String heading, String caption) {}

  /**
   * Reports the evidence tier for a site in the selected date+slot: only direct field readings
   * (Manual/CSV) are MEASURED; Open-Meteo is MODELED context; Seed/Synthetic are ILLUSTRATIVE and
   * never used in UHI math. Readings outside the selected slot are ignored.
   */
  private static String provenanceLabel(
      HeatCalculatorService.Site site, LocalDate date, HeatCalculatorService.Slot slot) {
    String label = HeatCalculatorService.provenanceLabel(site, date, slot);
    return "UNAVAILABLE".equals(label) ? "—" : label;
  }

  private static final class ProvenanceBadgeCell extends TableCell<HeatAnalysisResult, Object> {
    private final Label badge = Theme.style(new Label(), "provenance-badge");

    @Override
    protected void updateItem(Object item, boolean empty) {
      super.updateItem(item, empty);
      setText(null);
      setGraphic(null);
      if (empty || item == null) return;
      String label = item.toString();
      badge.setText(label);
      badge.getStyleClass().setAll("label", "provenance-badge");
      switch (label) {
        case "MEASURED" -> badge.getStyleClass().add("measured");
        case "MODELED" -> badge.getStyleClass().add("modeled");
        case "ILLUSTRATIVE" -> badge.getStyleClass().add("illustrative");
      }
      setGraphic(badge);
    }
  }

  private void notice(String message) {
    activity.setText(LocalTime.now(HeatCalculatorService.ZONE).withNano(0) + "  " + message);
  }

  private String fmt(Double value) {
    return value == null ? "Unavailable" : String.format(Locale.ROOT, "%.2f", value);
  }

  private void export() {
    auth.requireAdmin(currentUser); // service-layer guard: analysts cannot export snapshots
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
            new ReportDAO(ConnectionProvider.forRole("admin"))
                .save(day, selectedSlot, snap, "Exported PDF snapshot");
            Platform.runLater(
                () -> status.setText("PDF exported and matching snapshot metadata saved."));
          } catch (java.io.IOException | java.sql.SQLException exception) {
            LOGGER.log(Level.WARNING, "Unable to export PDF report", exception);
            Platform.runLater(() -> notice("PDF export failed. Check the application log."));
          }
        });
  }

  private void fetchWeather() {
    auth.requireAdmin(currentUser); // service-layer guard: analysts cannot fetch live readings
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
            int successes = readingDAO.addAll(readings);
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
          } catch (java.sql.SQLException | RuntimeException exception) {
            LOGGER.log(Level.WARNING, "Unable to fetch or save Open-Meteo readings", exception);
            Platform.runLater(
                () ->
                    notice(
                        "Weather fetch or save failed. Check the network and database connection."));
          }
        });
  }

  /** Map -> JavaFX: selecting a site on the map highlights its table row (the inspector). */
  private void handleMapSiteSelected(long id) {
    HeatCalculatorService.Site matchSite =
        sites.stream().filter(site -> site.location().id() == id).findFirst().orElse(null);
    if (matchSite == null || snapshot == null) return;
    HeatAnalysisResult match =
        snapshot.sites().stream()
            .filter(result -> result.location().id() == id)
            .findFirst()
            .orElse(null);
    if (match == null) return;
    suppressMapSync = true;
    table.getSelectionModel().select(match);
    suppressMapSync = false;
  }

  /** Map -> JavaFX: hovering a ward is surfaced in the status line. */
  private void handleMapWardHovered(String name) {
    if (name == null || name.isBlank()) return;
    notice("Ward: " + name);
  }
}
