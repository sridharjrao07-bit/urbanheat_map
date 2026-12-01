package com.uhims.ui;

import com.uhims.dao.*;
import com.uhims.model.*;
import com.uhims.service.*;
import javafx.application.Platform;
import javafx.animation.PauseTransition;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.web.WebView;
import javafx.stage.*;
import javafx.util.Duration;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import java.util.function.Function;

public class DashboardView {
    private final Stage stage;
    private final Label status = new Label("Loading readings…");
    private List<HeatCalculatorService.Site> sites = List.of();
    private HeatCalculatorService.Analysis snapshot;
    private boolean firstDataLoad = true;
    private final DatePicker date = new DatePicker(LocalDate.now(HeatCalculatorService.ZONE));
    private final ComboBox<HeatCalculatorService.Slot> slot = new ComboBox<>();
    private final TableView<HeatAnalysisResult> table = new TableView<>();
    private final WebView web = new WebView();
    private final MapViewBridge mapBridge = new MapViewBridge(web);
    private final TrendChartPane trend = new TrendChartPane();
    private final VBox simulator = new VBox(10, new Label("No monitored sites are available for this date."));

    public DashboardView(Stage stage) { this.stage = stage; status.setWrapText(true); }

    public void show() {
        slot.getItems().setAll(HeatCalculatorService.Slot.values());
        slot.setValue(HeatCalculatorService.Slot.Afternoon);
        Button analyze = new Button("Analyze"), pdf = new Button("Export PDF snapshot"), weather = new Button("Fetch Live Temperatures"), reload = new Button("Reload data");
        analyze.setOnAction(e -> analyze()); reload.setOnAction(e -> load()); pdf.setOnAction(e -> export()); weather.setOnAction(e -> fetchWeather());
        table.getColumns().add(column("Site", x -> x.location().name()));
        table.getColumns().add(column("Temperature °C", x -> fmt(x.temperatureC())));
        table.getColumns().add(column("UHI °C", x -> fmt(x.uhi())));
        table.getColumns().add(column("Zone", HeatAnalysisResult::zone));
        table.getColumns().add(column("Priority score", x -> x.priority() == null ? "Unavailable" : Integer.toString(x.roundedPriority())));
        table.getColumns().add(column("Action tier", HeatAnalysisResult::tier));
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS);
        table.getSelectionModel().selectedItemProperty().addListener((o, old, selected) -> {
            if (selected != null) simulator.getChildren().setAll(new SimulatorPane(selected).getChildren());
        });

        Tab priorities = new Tab("Priorities", table), map = new Tab("Map", web), dayNight = new Tab("Day vs night", trend);
        TabPane tabs = new TabPane(priorities, map, dayNight, new Tab("What-if", simulator),
                new Tab("Locations", new LocationManagerPane()), new Tab("Collect readings", new CollectionPane()),
                new Tab("Report history", new ReportHistoryPane()));
        tabs.getTabs().forEach(t -> t.setClosable(false));
        PauseTransition resizeMap = new PauseTransition(Duration.millis(200));
        resizeMap.setOnFinished(e -> web.getEngine().executeScript("if(window.invalidateHeatMapSize) window.invalidateHeatMapSize()"));
        tabs.getSelectionModel().selectedItemProperty().addListener((o, old, selected) -> {
            if (selected == map) resizeMap.playFromStart();
            if (selected == dayNight && !sites.isEmpty()) trend.configure(sites, date.getValue());
        });

        VBox root = new VBox(8, new HBox(8, date, slot, analyze, reload, weather, pdf), status, tabs);
        root.setPadding(new Insets(12)); VBox.setVgrow(tabs, Priority.ALWAYS);
        stage.setTitle("Bengaluru Urban Heat Monitor"); stage.setScene(new Scene(root, 1100, 760)); stage.show();
        web.getEngine().load(Objects.requireNonNull(getClass().getResource("/map/map.html")).toExternalForm());
        load();
    }

    private TableColumn<HeatAnalysisResult,Object> column(String name, Function<HeatAnalysisResult,Object> value) {
        TableColumn<HeatAnalysisResult,Object> c = new TableColumn<>(name);
        c.setCellValueFactory(cell -> new javafx.beans.property.ReadOnlyObjectWrapper<>(value.apply(cell.getValue())));
        return c;
    }

    private void load() {
        status.setText("Connecting to Supabase…");
        new Thread(() -> {
            try {
                sites = new ReadingDAO().allSites();
                LocalDate latest = sites.stream().flatMap(s -> s.readings().stream())
                        .map(r -> r.recordedAt().atZone(HeatCalculatorService.ZONE).toLocalDate())
                        .max(LocalDate::compareTo).orElse(null);
                boolean chooseLatest = firstDataLoad;
                if (firstDataLoad) {
                    firstDataLoad = false;
                }
                Platform.runLater(() -> { if (chooseLatest && latest != null) date.setValue(latest); analyze(); });
            } catch (Exception e) {
                Platform.runLater(() -> status.setText("Supabase unavailable. Check Session Pooler host, port 5432, credentials, IPv4 network access, and sslmode=require. " + e.getMessage()));
            }
        }).start();
    }

    private void analyze() {
        if (sites.isEmpty()) { status.setText("No database readings loaded."); return; }
        snapshot = HeatCalculatorService.analyze(sites, date.getValue(), slot.getValue(), Instant.now());
        table.getItems().setAll(snapshot.sites());
        status.setText("Baseline: " + snapshot.provenance() + " | Coverage " + snapshot.coverage() + "/" + snapshot.eligibleSites()
                + " monitored non-reference sites | monitored-site mean " + fmt(snapshot.meanTemperature()) + " °C (not Bengaluru average)"
                + " | mean UHI " + fmt(snapshot.meanUhi()) + " °C | hottest "
                + (snapshot.hottest() == null ? "Unavailable" : snapshot.hottest().location().name()));
        mapBridge.render(snapshot.sites()); trend.configure(sites, date.getValue());
        snapshot.sites().stream().filter(x -> !x.location().reference()).findFirst().ifPresent(table.getSelectionModel()::select);
    }

    private String fmt(Double value) { return value == null ? "Unavailable" : String.format(Locale.ROOT, "%.2f", value); }

    private void export() {
        if (snapshot == null) return;
        FileChooser fc = new FileChooser(); fc.setInitialFileName("urban-heat-" + date.getValue() + "-" + slot.getValue() + ".pdf");
        var file = fc.showSaveDialog(stage); if (file == null) return;
        var snap = snapshot; var day = date.getValue(); var selectedSlot = slot.getValue(); status.setText("Writing PDF and report history…");
        new Thread(() -> {
            try {
                new PdfReportService().export(Path.of(file.toURI()), day, selectedSlot, snap);
                new ReportDAO().save(day, selectedSlot, snap, "Exported PDF snapshot");
                Platform.runLater(() -> status.setText("PDF exported and matching snapshot metadata saved."));
            } catch (Exception e) { Platform.runLater(() -> status.setText("Export failed: " + e.getMessage())); }
        }).start();
    }

    private void fetchWeather() {
        status.setText("Fetching Open-Meteo readings…");
        new Thread(() -> {
            int successes = 0; List<String> failures = new ArrayList<>();
            try {
                for (var result : new WeatherApiService().fetch(new LocationDAO().all())) {
                    if (result.reading() != null) { new ReadingDAO().add(result.reading()); successes++; }
                    else failures.add(result.location().name() + ": " + result.error());
                }
                int count = successes;
                Platform.runLater(() -> { status.setText("Open-Meteo successes: " + count + "; failures: " + String.join("; ", failures)); load(); });
            } catch (Exception e) { Platform.runLater(() -> status.setText("Weather fetch/database save failed: " + e.getMessage())); }
        }).start();
    }
}
