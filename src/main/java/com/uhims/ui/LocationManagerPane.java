package com.uhims.ui;

import com.uhims.dao.LocationDAO;
import com.uhims.model.AreaType;
import com.uhims.model.Location;
import java.util.logging.Level;
import java.util.logging.Logger;
import javafx.application.Platform;
import javafx.scene.control.*;
import javafx.scene.layout.*;

public class LocationManagerPane extends VBox {
  private static final Logger LOGGER = Logger.getLogger(LocationManagerPane.class.getName());
  private final TableView<Location> table = new TableView<>();
  private final LocationDAO dao = new LocationDAO();

  public LocationManagerPane() {
    this(true);
  }

  public LocationManagerPane(boolean writable) {
    setSpacing(8);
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
      TableColumn<Location, Object> c = new TableColumn<>(def[0]);
      c.setPrefWidth(
          switch (def[1]) {
            case "code" -> 90;
            case "name" -> 200;
            case "areaType" -> 135;
            case "reference" -> 110;
            default -> 92;
          });
      c.setCellValueFactory(
          cell -> {
            Location l = cell.getValue();
            Object v =
                switch (def[1]) {
                  case "code" -> l.code();
                  case "name" -> l.name();
                  case "areaType" -> l.areaType().label();
                  case "reference" -> l.reference() ? "Yes" : "No";
                  case "vegetation" -> l.vegetation();
                  case "builtUp" -> l.builtUp();
                  case "roadCoverage" -> l.roadCoverage();
                  default -> l.traffic();
                };
            return new javafx.beans.property.ReadOnlyObjectWrapper<>(v);
          });
      table.getColumns().add(c);
    }
    table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS);
    Button reload = new Button("Reload");
    reload.setOnAction(e -> load());
    HBox actions = new HBox(8);
    if (writable) {
      Button add = new Button("Add"),
          edit = new Button("Edit selected"),
          del = new Button("Delete selected");
      add.setOnAction(e -> edit(null));
      edit.setOnAction(e -> edit(table.getSelectionModel().getSelectedItem()));
      del.setOnAction(e -> delete());
      actions.getChildren().addAll(add, edit, del);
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
          } catch (Exception e) {
            LOGGER.log(Level.WARNING, "Unable to load locations", e);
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
    Dialog<Location> d = new Dialog<>();
    d.setTitle(old == null ? "Add location" : "Edit location");
    ButtonType save = new ButtonType("Save", ButtonBar.ButtonData.OK_DONE);
    d.getDialogPane().getButtonTypes().addAll(save, ButtonType.CANCEL);
    GridPane g = new GridPane();
    g.setHgap(8);
    g.setVgap(7);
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
    TextField[] f = new TextField[values.length];
    for (int i = 0; i < f.length; i++) f[i] = new TextField(values[i]);
    for (int i = 0; i < 4; i++) g.addRow(i, new Label(labels[i]), f[i]);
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
    g.addRow(4, new Label("Area type"), area);
    CheckBox reference = new CheckBox("Green reference site");
    reference.setSelected(old != null && old.reference());
    g.addRow(5, new Label("Reference?"), reference);
    for (int i = 4; i < f.length; i++) g.addRow(i + 2, new Label(labels[i]), f[i]);
    Label remain = new Label();
    Runnable rem =
        () -> {
          try {
            remain.setText(
                "Remaining open land/water: "
                    + (100
                        - Double.parseDouble(f[4].getText())
                        - Double.parseDouble(f[5].getText())
                        - Double.parseDouble(f[6].getText()))
                    + "%");
          } catch (Exception ex) {
            remain.setText("Enter numeric land-use percentages");
          }
        };
    for (int i = 4; i <= 6; i++) f[i].textProperty().addListener((o, a, b) -> rem.run());
    rem.run();
    g.add(remain, 1, 10);
    d.getDialogPane().setContent(g);
    Button saveButton = (Button) d.getDialogPane().lookupButton(save);
    Runnable validate =
        () -> {
          try {
            Location l =
                new Location(
                    old == null ? 0 : old.id(),
                    f[0].getText(),
                    f[1].getText(),
                    Double.parseDouble(f[2].getText()),
                    Double.parseDouble(f[3].getText()),
                    area.getValue(),
                    reference.isSelected(),
                    Double.parseDouble(f[4].getText()),
                    Double.parseDouble(f[5].getText()),
                    Double.parseDouble(f[6].getText()),
                    Double.parseDouble(f[7].getText()));
            l.validate();
            saveButton.setDisable(false);
          } catch (Exception ex) {
            saveButton.setDisable(true);
          }
        };
    for (TextField field : f) field.textProperty().addListener((o, a, b) -> validate.run());
    area.valueProperty().addListener((o, a, b) -> validate.run());
    reference.selectedProperty().addListener((o, a, b) -> validate.run());
    validate.run();
    d.setResultConverter(
        b -> {
          if (b != save) return null;
          try {
            Location l =
                new Location(
                    old == null ? 0 : old.id(),
                    f[0].getText(),
                    f[1].getText(),
                    Double.parseDouble(f[2].getText()),
                    Double.parseDouble(f[3].getText()),
                    area.getValue(),
                    reference.isSelected(),
                    Double.parseDouble(f[4].getText()),
                    Double.parseDouble(f[5].getText()),
                    Double.parseDouble(f[6].getText()),
                    Double.parseDouble(f[7].getText()));
            l.validate();
            return l;
          } catch (Exception ex) {
            new Alert(Alert.AlertType.ERROR, "Invalid location: " + ex.getMessage()).showAndWait();
            return null;
          }
        });
    d.showAndWait()
        .ifPresent(
            l ->
                UiExecutor.execute(
                    () -> {
                      try {
                        dao.save(l);
                        load();
                      } catch (Exception ex) {
                        LOGGER.log(Level.WARNING, "Unable to save location", ex);
                        Platform.runLater(
                            () ->
                                new Alert(
                                        Alert.AlertType.ERROR,
                                        "Save failed. Check the application log for details.")
                                    .show());
                      }
                    }));
  }

  private void delete() {
    Location l = table.getSelectionModel().getSelectedItem();
    if (l == null) return;
    Alert a =
        new Alert(
            Alert.AlertType.CONFIRMATION,
            "Delete " + l.name() + "? This cascades to its temperature readings.",
            ButtonType.CANCEL,
            ButtonType.OK);
    a.showAndWait()
        .filter(b -> b == ButtonType.OK)
        .ifPresent(
            b ->
                UiExecutor.execute(
                    () -> {
                      try {
                        dao.delete(l.id());
                        load();
                      } catch (Exception ex) {
                        LOGGER.log(Level.WARNING, "Unable to delete location", ex);
                        Platform.runLater(
                            () ->
                                new Alert(
                                        Alert.AlertType.ERROR,
                                        "Delete failed. Check the application log for details.")
                                    .show());
                      }
                    }));
  }
}
