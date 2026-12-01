package com.uhims.ui;

import com.uhims.dao.LocationDAO;
import com.uhims.model.Location;
import javafx.application.Platform;
import javafx.scene.control.*;
import javafx.scene.layout.*;

public class LocationManagerPane extends VBox {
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
          {"Vegetation", "vegetation"},
          {"Built-up", "builtUp"},
          {"Road", "roadCoverage"},
          {"Traffic index", "traffic"}
        }) {
      TableColumn<Location, Object> c = new TableColumn<>(def[0]);
      c.setCellValueFactory(
          cell -> {
            Location l = cell.getValue();
            Object v =
                switch (def[1]) {
                  case "code" -> l.code();
                  case "name" -> l.name();
                  case "areaType" -> l.areaType();
                  case "vegetation" -> l.vegetation();
                  case "builtUp" -> l.builtUp();
                  case "roadCoverage" -> l.roadCoverage();
                  default -> l.traffic();
                };
            return new javafx.beans.property.ReadOnlyObjectWrapper<>(v);
          });
      table.getColumns().add(c);
    }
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
    new Thread(
            () -> {
              try {
                var rows = dao.all();
                Platform.runLater(() -> table.getItems().setAll(rows));
              } catch (Exception e) {
                Platform.runLater(
                    () ->
                        new Alert(
                                Alert.AlertType.ERROR,
                                "Could not load locations: " + e.getMessage())
                            .show());
              }
            })
        .start();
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
      "Area type",
      "Reference?",
      "Vegetation %",
      "Built-up %",
      "Road %",
      "Traffic index"
    };
    TextField[] f = new TextField[labels.length];
    String[] values =
        old == null
            ? new String[] {
              "", "", "12.97", "77.59", "Residential", "false", "20", "50", "15", "50"
            }
            : new String[] {
              old.code(),
              old.name(),
              "" + old.latitude(),
              "" + old.longitude(),
              old.areaType(),
              "" + old.reference(),
              "" + old.vegetation(),
              "" + old.builtUp(),
              "" + old.roadCoverage(),
              "" + old.traffic()
            };
    for (int i = 0; i < f.length; i++) {
      f[i] = new TextField(values[i]);
      g.addRow(i, new Label(labels[i]), f[i]);
    }
    ComboBox<String> area = new ComboBox<>();
    area.getItems()
        .setAll("Commercial", "Residential", "Industrial", "IT Corridor", "Green/Reference");
    area.setValue(values[4]);
    g.addRow(4, new Label("Area type"), area);
    Label remain = new Label();
    Runnable rem =
        () -> {
          try {
            remain.setText(
                "Remaining open land/water: "
                    + (100
                        - Double.parseDouble(f[6].getText())
                        - Double.parseDouble(f[7].getText())
                        - Double.parseDouble(f[8].getText()))
                    + "%");
          } catch (Exception ex) {
            remain.setText("Enter numeric land-use percentages");
          }
        };
    for (int i = 6; i <= 8; i++) f[i].textProperty().addListener((o, a, b) -> rem.run());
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
                    Boolean.parseBoolean(f[5].getText()),
                    Double.parseDouble(f[6].getText()),
                    Double.parseDouble(f[7].getText()),
                    Double.parseDouble(f[8].getText()),
                    Double.parseDouble(f[9].getText()));
            l.validate();
            saveButton.setDisable(false);
          } catch (Exception ex) {
            saveButton.setDisable(true);
          }
        };
    for (TextField field : f) field.textProperty().addListener((o, a, b) -> validate.run());
    area.valueProperty().addListener((o, a, b) -> validate.run());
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
                    Boolean.parseBoolean(f[5].getText()),
                    Double.parseDouble(f[6].getText()),
                    Double.parseDouble(f[7].getText()),
                    Double.parseDouble(f[8].getText()),
                    Double.parseDouble(f[9].getText()));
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
                new Thread(
                        () -> {
                          try {
                            dao.save(l);
                            load();
                          } catch (Exception ex) {
                            Platform.runLater(
                                () ->
                                    new Alert(
                                            Alert.AlertType.ERROR,
                                            "Save failed: " + ex.getMessage())
                                        .show());
                          }
                        })
                    .start());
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
                new Thread(
                        () -> {
                          try {
                            dao.delete(l.id());
                            load();
                          } catch (Exception ex) {
                            Platform.runLater(
                                () ->
                                    new Alert(
                                            Alert.AlertType.ERROR,
                                            "Delete failed: " + ex.getMessage())
                                        .show());
                          }
                        })
                    .start());
  }
}
