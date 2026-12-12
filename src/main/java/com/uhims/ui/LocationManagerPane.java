package com.uhims.ui;

import com.uhims.dao.ConnectionProvider;
import com.uhims.dao.LocationDAO;
import com.uhims.dao.UserDAO;
import com.uhims.model.AreaType;
import com.uhims.model.Location;
import com.uhims.model.User;
import com.uhims.service.AuthService;
import java.util.logging.Level;
import java.util.logging.Logger;
import javafx.application.Platform;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

public class LocationManagerPane extends VBox {
  private static final Logger LOGGER = Logger.getLogger(LocationManagerPane.class.getName());
  private final TableView<Location> table = new TableView<>();
  private final LocationDAO dao;
  private final AuthService auth = new AuthService(new UserDAO());
  private final User currentUser;

  public LocationManagerPane() {
    this(null);
  }

  public LocationManagerPane(User currentUser) {
    this.currentUser = currentUser;
    this.dao =
        new LocationDAO(
            ConnectionProvider.forRole(
                currentUser != null && "admin".equals(currentUser.role()) ? "admin" : "analyst"));
    setSpacing(8);
    // Read-only tabs remain open for analysts; only the mutating actions require admin.
    boolean writable = currentUser != null && "admin".equals(currentUser.role());
    for (String[] def :
        new String[][] {
          {"Code", "code"},
          {"Name", "name"},
          {"Area type", "areaType"},
          {"Reference", "reference"},
          {"Vegetation", "vegetation"},
          {"Built-up", "builtUp"},
          {"Road", "roadCoverage"},
          {"Traffic index", "traffic"}
        }) {
      TableColumn<Location, Object> tableColumn = new TableColumn<>(def[0]);
      tableColumn.setPrefWidth(
          switch (def[1]) {
            case "code" -> 90;
            case "name" -> 200;
            case "areaType" -> 135;
            case "reference" -> 110;
            default -> 92;
          });
      tableColumn.setCellValueFactory(
          cell -> {
            Location location = cell.getValue();
            Object cellValue =
                switch (def[1]) {
                  case "code" -> location.code();
                  case "name" -> location.name();
                  case "areaType" -> location.areaType().label();
                  case "reference" -> location.reference() ? "Yes" : "No";
                  case "vegetation" -> location.vegetation();
                  case "builtUp" -> location.builtUp();
                  case "roadCoverage" -> location.roadCoverage();
                  default -> location.traffic();
                };
            return new javafx.beans.property.ReadOnlyObjectWrapper<>(cellValue);
          });
      table.getColumns().add(tableColumn);
    }
    table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS);
    Button reload = new Button("Reload");
    reload.setOnAction(event -> load());
    HBox actions = new HBox(8);
    if (writable) {
      Button add = new Button("Add"),
          edit = new Button("Edit selected"),
          archiveButton = new Button("Archive selected");
      add.setOnAction(event -> edit(null));
      edit.setOnAction(event -> edit(table.getSelectionModel().getSelectedItem()));
      archiveButton.setOnAction(event -> archive());
      actions.getChildren().addAll(add, edit, archiveButton);
    }
    actions.getChildren().add(reload);
    getChildren().addAll(actions, table);
    load();
  }

  private void load() {
    UiExecutor.execute(
        () -> {
          try {
            var rows = dao.all();
            Platform.runLater(() -> table.getItems().setAll(rows));
          } catch (java.sql.SQLException exception) {
            LOGGER.log(Level.WARNING, "Unable to load locations", exception);
            Platform.runLater(
                () ->
                    new Alert(
                            Alert.AlertType.ERROR,
                            "Could not load locations. Check the application log for details.")
                        .show());
          }
        });
  }

  private void edit(Location old) {
    auth.requireAdmin(currentUser); // service-layer guard: analysts cannot mutate locations
    Dialog<Location> dialog = new Dialog<>();
    dialog.setTitle(old == null ? "Add location" : "Edit location");
    ButtonType save = new ButtonType("Save", ButtonBar.ButtonData.OK_DONE);
    dialog.getDialogPane().getButtonTypes().addAll(save, ButtonType.CANCEL);
    GridPane grid = new GridPane();
    grid.setHgap(8);
    grid.setVgap(7);
    String[] labels = {
      "Code",
      "Name",
      "Latitude",
      "Longitude",
      "Vegetation %",
      "Built-up %",
      "Road %",
      "Traffic index"
    };
    String[] values =
        old == null
            ? new String[] {"", "", "12.97", "77.59", "20", "50", "15", "50"}
            : new String[] {
              old.code(),
              old.name(),
              "" + old.latitude(),
              "" + old.longitude(),
              "" + old.vegetation(),
              "" + old.builtUp(),
              "" + old.roadCoverage(),
              "" + old.traffic()
            };
    TextField[] fields = new TextField[values.length];
    for (int fieldIndex = 0; fieldIndex < fields.length; fieldIndex++)
      fields[fieldIndex] = new TextField(values[fieldIndex]);
    for (int rowIndex = 0; rowIndex < 4; rowIndex++)
      grid.addRow(rowIndex, new Label(labels[rowIndex]), fields[rowIndex]);
    ComboBox<AreaType> area = new ComboBox<>();
    area.getItems().setAll(AreaType.values());
    area.setConverter(
        new javafx.util.StringConverter<>() {
          @Override
          public String toString(AreaType value) {
            return value == null ? "" : value.label();
          }

          @Override
          public AreaType fromString(String value) {
            return AreaType.fromLabel(value);
          }
        });
    area.setValue(old == null ? AreaType.RESIDENTIAL : old.areaType());
    grid.addRow(4, new Label("Area type"), area);
    CheckBox reference = new CheckBox("Green reference site");
    reference.setSelected(old != null && old.reference());
    grid.addRow(5, new Label("Reference?"), reference);
    for (int fieldIndex = 4; fieldIndex < fields.length; fieldIndex++)
      grid.addRow(fieldIndex + 2, new Label(labels[fieldIndex]), fields[fieldIndex]);
    Label remain = new Label();
    Runnable rem =
        () -> {
          try {
            remain.setText(
                "Remaining open land/water: "
                    + (100
                        - Double.parseDouble(fields[4].getText())
                        - Double.parseDouble(fields[5].getText())
                        - Double.parseDouble(fields[6].getText()))
                    + "%");
          } catch (NumberFormatException exception) {
            remain.setText("Enter numeric land-use percentages");
          }
        };
    for (int fieldIndex = 4; fieldIndex <= 6; fieldIndex++)
      fields[fieldIndex].textProperty().addListener((observable, oldValue, newValue) -> rem.run());
    rem.run();
    grid.add(remain, 1, 10);
    dialog.getDialogPane().setContent(grid);
    Button saveButton = (Button) dialog.getDialogPane().lookupButton(save);
    Runnable validate =
        () -> {
          try {
            Location candidate =
                new Location(
                    old == null ? 0 : old.id(),
                    fields[0].getText(),
                    fields[1].getText(),
                    Double.parseDouble(fields[2].getText()),
                    Double.parseDouble(fields[3].getText()),
                    area.getValue(),
                    reference.isSelected(),
                    Double.parseDouble(fields[4].getText()),
                    Double.parseDouble(fields[5].getText()),
                    Double.parseDouble(fields[6].getText()),
                    Double.parseDouble(fields[7].getText()));
            candidate.validate();
            saveButton.setDisable(false);
          } catch (IllegalArgumentException exception) {
            saveButton.setDisable(true);
          }
        };
    for (TextField field : fields)
      field.textProperty().addListener((observable, oldValue, newValue) -> validate.run());
    area.valueProperty().addListener((observable, oldValue, newValue) -> validate.run());
    reference.selectedProperty().addListener((observable, oldValue, newValue) -> validate.run());
    validate.run();
    dialog.setResultConverter(
        button -> {
          if (button != save) return null;
          try {
            Location candidate =
                new Location(
                    old == null ? 0 : old.id(),
                    fields[0].getText(),
                    fields[1].getText(),
                    Double.parseDouble(fields[2].getText()),
                    Double.parseDouble(fields[3].getText()),
                    area.getValue(),
                    reference.isSelected(),
                    Double.parseDouble(fields[4].getText()),
                    Double.parseDouble(fields[5].getText()),
                    Double.parseDouble(fields[6].getText()),
                    Double.parseDouble(fields[7].getText()));
            candidate.validate();
            return candidate;
          } catch (IllegalArgumentException exception) {
            new Alert(Alert.AlertType.ERROR, "Invalid location: " + exception.getMessage())
                .showAndWait();
            return null;
          }
        });
    dialog
        .showAndWait()
        .ifPresent(
            location ->
                UiExecutor.execute(
                    () -> {
                      try {
                        int updatedRows = dao.save(location);
                        if (location.id() != 0 && updatedRows == 0) {
                          Platform.runLater(
                              () ->
                                  new Alert(
                                          Alert.AlertType.WARNING,
                                          "This location no longer exists or has been archived. Reload locations before editing.")
                                      .show());
                        } else {
                          load();
                        }
                      } catch (java.sql.SQLException exception) {
                        LOGGER.log(Level.WARNING, "Unable to save location", exception);
                        Platform.runLater(
                            () ->
                                new Alert(
                                        Alert.AlertType.ERROR,
                                        "Save failed. Check the application log for details.")
                                    .show());
                      }
                    }));
  }

  private void archive() {
    auth.requireAdmin(currentUser); // service-layer guard: analysts cannot archive locations
    Location location = table.getSelectionModel().getSelectedItem();
    if (location == null) return;
    Alert alert =
        new Alert(
            Alert.AlertType.CONFIRMATION,
            "Archive "
                + location.name()
                + "? Its history will be retained and excluded from analysis.",
            ButtonType.CANCEL,
            ButtonType.OK);
    alert
        .showAndWait()
        .filter(button -> button == ButtonType.OK)
        .ifPresent(
            ignoredButton ->
                UiExecutor.execute(
                    () -> {
                      try {
                        dao.archive(location.id());
                        load();
                      } catch (java.sql.SQLException exception) {
                        LOGGER.log(Level.WARNING, "Unable to archive location", exception);
                        Platform.runLater(
                            () ->
                                new Alert(
                                        Alert.AlertType.ERROR,
                                        "Archive failed. Check the application log for details.")
                                    .show());
                      }
                    }));
  }
}
