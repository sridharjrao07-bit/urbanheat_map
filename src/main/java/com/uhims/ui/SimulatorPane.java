package com.uhims.ui;

import com.uhims.model.HeatAnalysisResult;
import com.uhims.service.SimulatorService;
import java.util.Locale;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

public class SimulatorPane extends VBox {
  public SimulatorPane(HeatAnalysisResult result) {
    setSpacing(14);
    if (result == null || result.uhi() == null) {
      getChildren()
          .add(
              Theme.style(
                  new Label("A selected site with an available UHI baseline is required."),
                  "muted"));
      return;
    }
    var location = result.location();
    getChildren()
        .add(Theme.style(new Label("Scenario for: " + location.name()), "section-title"));
    Label description =
        new Label(
            "Scenario only: observed UHI remains fixed. Pavement and built-up sliders reduce score factors, not mapped land area. New vegetation uses remaining open land/water; no values are saved.");
    description.setWrapText(true);
    description.getStyleClass().add("muted");
    getChildren().add(description);

    Slider vegetation =
        new Slider(
            location.vegetation(),
            location.vegetation() + location.remainingLand(),
            location.vegetation());
    Slider pavement = new Slider(0, 100, 0);
    Slider builtMitigation = new Slider(0, 100, 0);
    Slider traffic = new Slider(0, 100, location.traffic());
    Label values = Theme.style(new Label(), "result-readout");
    values.setMaxWidth(Double.MAX_VALUE);
    values.setWrapText(true);
    getChildren()
        .addAll(
            slider("Vegetation % (uses open land budget)", vegetation),
            slider("Cool-pavement adoption % (score factor only)", pavement),
            slider("Built-up mitigation % (score factor only)", builtMitigation),
            slider("Traffic density index", traffic),
            values);

    Runnable update =
        () -> {
          var simulation =
              new SimulatorService()
                  .simulate(
                      location,
                      result.uhi(),
                      vegetation.getValue(),
                      pavement.getValue(),
                      builtMitigation.getValue(),
                      traffic.getValue());
          values.setText(
              String.format(
                  Locale.ROOT,
                  "Baseline %.2f (%s) → scenario %.2f (%s); change %+.2f points",
                  simulation.baselineScore(),
                  simulation.baselineTier(),
                  simulation.scenarioScore(),
                  simulation.scenarioTier(),
                  simulation.scenarioScore() - simulation.baselineScore()));
        };
    for (Slider slider : new Slider[] {vegetation, pavement, builtMitigation, traffic})
      slider.valueProperty().addListener((observable, before, after) -> update.run());
    update.run();
  }

  private HBox slider(String name, Slider slider) {
    Label readout = Theme.style(new Label(), "slider-readout");
    readout.setMinWidth(52);
    Runnable update = () -> readout.setText(String.format(Locale.ROOT, "%.1f", slider.getValue()));
    slider.valueProperty().addListener((observable, before, after) -> update.run());
    update.run();
    Label nameLabel = new Label(name);
    nameLabel.setMinWidth(300);
    nameLabel.setLabelFor(slider);
    HBox row = new HBox(12, nameLabel, slider, readout);
    row.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
    HBox.setHgrow(slider, Priority.ALWAYS);
    return row;
  }
}
