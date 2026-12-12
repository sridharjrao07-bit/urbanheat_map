package com.uhims.ui;

import com.opencsv.CSVWriter;
import com.uhims.dao.ConnectionProvider;
import com.uhims.dao.LocationDAO;
import com.uhims.dao.ReadingDAO;
import com.uhims.dao.UserDAO;
import com.uhims.model.Location;
import com.uhims.model.ReadingSource;
import com.uhims.model.TemperatureReading;
import com.uhims.model.User;
import com.uhims.service.AuthService;
import com.uhims.service.CsvImportService;
import com.uhims.service.HeatCalculatorService;
import java.nio.file.Files;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

public class CollectionPane extends VBox {
  private static final Logger LOGGER = Logger.getLogger(CollectionPane.class.getName());
  private final ComboBox<Location> location = new ComboBox<>();
  private final DatePicker date = new DatePicker(LocalDate.now(HeatCalculatorService.ZONE));
  private final TextField time = new TextField("14:00");
  private final TextField temperature = new TextField();
  private final Label status = new Label();
  private final AuthService auth = new AuthService(new UserDAO());
  private final User currentUser;

  public CollectionPane() {
    this(null);
  }

  public CollectionPane(User currentUser) {
    this.currentUser = currentUser;
    setSpacing(10);
    DatePickerFormat.apply(date);
    location.setConverter(
        new javafx.util.StringConverter<>() {
          @Override
          public String toString(Location value) {
            return value == null ? "" : value.code() + " — " + value.name();
          }

          @Override
          public Location fromString(String value) {
            return null;
          }
        });
    // Read-only tabs remain open for analysts; only the mutating actions require admin.
    boolean writable = currentUser != null && "admin".equals(currentUser.role());
    Button refresh = new Button("Load locations");
    Button export = new Button("Export readings CSV");
    refresh.setOnAction(event -> load());
    export.setOnAction(event -> export());
    HBox actions = new HBox(8, refresh);
    if (writable) {
      Button save = new Button("Save manual reading");
      Button importCsv = new Button("Import CSV");
      save.setOnAction(event -> save());
      importCsv.setOnAction(event -> importCsv());
      getChildren()
          .add(
              new HBox(
                  8,
                  location,
                  date,
                  new Label("Local time HH:mm"),
                  time,
                  new Label("°C"),
                  temperature,
                  save));
      actions.getChildren().add(importCsv);
    } else {
      getChildren()
          .add(new Label("Analyst access is read-only. You can review and export readings."));
    }
    actions.getChildren().add(export);
    getChildren()
        .addAll(new Label("Manual readings use Asia/Kolkata local time."), actions, status);
    load();
  }

  private void load() {
    UiExecutor.execute(
        () -> {
          try {
            var locations = new LocationDAO().all();
            Platform.runLater(() -> location.getItems().setAll(locations));
          } catch (java.sql.SQLException exception) {
            LOGGER.log(Level.WARNING, "Unable to load collection locations", exception);
            Platform.runLater(
                () ->
                    status.setText(
                        "Locations could not be loaded. Check the database connection."));
          }
        });
  }

  private void save() {
    auth.requireAdmin(currentUser); // service-layer guard: analysts cannot save readings
    try {
      Location selected = location.getValue();
      if (selected == null) throw new IllegalArgumentException("Select a location");
      LocalDateTime local = manualReadingDateTime(date.getValue(), time.getText());
      double value = Double.parseDouble(temperature.getText());
      TemperatureReading reading =
          new TemperatureReading(
              selected.id(),
              value,
              local.atZone(HeatCalculatorService.ZONE).toInstant(),
              ReadingSource.MANUAL);
      UiExecutor.execute(
          () -> {
            try {
              int inserted = new ReadingDAO(ConnectionProvider.forRole("admin")).add(reading);
              Platform.runLater(
                  () ->
                      status.setText(
                          inserted == 0
                              ? "A reading already exists for this site and time."
                              : "Manual reading saved."));
            } catch (java.sql.SQLException exception) {
              LOGGER.log(Level.WARNING, "Unable to save manual reading", exception);
              Platform.runLater(
                  () ->
                      status.setText(
                          "Reading could not be saved. Check the database and selected date/time."));
            } catch (RuntimeException exception) {
              Platform.runLater(
                  () ->
                      handleRuntimeSaveFailure(
                          exception,
                          failure ->
                              LOGGER.log(
                                  Level.SEVERE, "Unexpected error saving manual reading", failure),
                          status::setText));
            }
          });
    } catch (java.time.DateTimeException | IllegalArgumentException exception) {
      status.setText("Enter a valid location, date, local time, and temperature.");
    }
  }

  static LocalDateTime manualReadingDateTime(LocalDate selectedDate, String localTime) {
    if (selectedDate == null) throw new IllegalArgumentException("Select a date");
    return LocalDateTime.of(selectedDate, LocalTime.parse(localTime));
  }

  static void handleRuntimeSaveFailure(
      RuntimeException failure,
      Consumer<RuntimeException> logFailure,
      Consumer<String> updateStatus) {
    logFailure.accept(failure);
    updateStatus.accept("Reading could not be saved because of an unexpected error.");
  }

  private void importCsv() {
    auth.requireAdmin(currentUser); // service-layer guard: analysts cannot import readings
    FileChooser chooser = new FileChooser();
    chooser.setTitle("Import reading CSV");
    var file = chooser.showOpenDialog(getScene().getWindow());
    if (file == null) return;
    status.setText("Importing rows…");
    UiExecutor.execute(
        () -> {
          try {
            var locations = new LocationDAO().all();
            var result =
                new CsvImportService()
                    .importFile(
                        file.toPath(),
                        locations,
                        new ReadingDAO(ConnectionProvider.forRole("admin")));
            Platform.runLater(
                () ->
                    status.setText(
                        "Imported "
                            + result.imported()
                            + "; duplicates skipped "
                            + result.duplicates()
                            + "; rejected "
                            + result.errors().size()
                            + " "
                            + result.errors()));
          } catch (java.io.IOException | java.sql.SQLException exception) {
            LOGGER.log(Level.WARNING, "Unable to import CSV readings", exception);
            Platform.runLater(
                () ->
                    status.setText(
                        "CSV import failed. Check the file format and database connection."));
          }
        });
  }

  private void export() {
    FileChooser chooser = new FileChooser();
    chooser.setInitialFileName("readings.csv");
    var file = chooser.showSaveDialog(getScene().getWindow());
    if (file == null) return;
    UiExecutor.execute(
        () -> {
          try (CSVWriter writer = new CSVWriter(Files.newBufferedWriter(file.toPath()))) {
            writer.writeNext(
                new String[] {
                  "location_code", "recorded_at", "temperature_c", "source", "model_grid_cell"
                });
            for (String[] row : new ReadingDAO().exportRows()) writer.writeNext(row);
            Platform.runLater(() -> status.setText("Reading CSV exported."));
          } catch (java.io.IOException | java.sql.SQLException exception) {
            LOGGER.log(Level.WARNING, "Unable to export CSV readings", exception);
            Platform.runLater(
                () ->
                    status.setText(
                        "CSV export failed. Check file permissions and database connection."));
          }
        });
  }
}
