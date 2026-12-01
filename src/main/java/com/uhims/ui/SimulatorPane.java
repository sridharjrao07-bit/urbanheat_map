package com.uhims.ui;

import com.uhims.model.*;
import com.uhims.service.HeatCalculatorService;
import javafx.scene.control.*;
import javafx.scene.layout.*;

public class SimulatorPane extends VBox {
  public SimulatorPane(HeatAnalysisResult result) {
    setSpacing(10);
    if (result == null || result.uhi() == null) {
      getChildren().add(new Label("A selected site with an available UHI baseline is required."));
      return;
    }
    Location l = result.location();
    Slider veg = new Slider(l.vegetation(), l.vegetation() + l.remainingLand(), l.vegetation()),
        pave = new Slider(0, 100, 0),
        built = new Slider(0, 100, 0),
        traffic = new Slider(0, 100, l.traffic());
    Label values = new Label();
    getChildren()
        .add(
            new Label(
                "Scenario only: observed UHI remains fixed. Pavement and built-up sliders reduce score factors, not mapped land area. New vegetation uses remaining open land/water; no values are saved."));
    add("Vegetation % (uses open land budget)", veg);
    add("Cool-pavement adoption % (score factor only)", pave);
    add("Built-up mitigation % (score factor only)", built);
    add("Traffic density index", traffic);
    getChildren().add(values);
    Runnable update =
        () -> {
          double h = Math.max(0, Math.min(1, result.uhi() / 10));
          double base = HeatCalculatorService.priority(result.uhi(), l);
          double score =
              100
                  * (.35 * h
                      + .30 * (1 - veg.getValue() / 100)
                      + .15 * l.builtUp() / 100 * (1 - built.getValue() / 100)
                      + .10 * l.roadCoverage() / 100 * (1 - pave.getValue() / 100)
                      + .10 * traffic.getValue() / 100);
          int rounded = (int) Math.round(score);
          values.setText(
              String.format(
                  "Baseline %.1f (%s) → scenario %.1f (%s); change %+.1f points",
                  base,
                  HeatCalculatorService.tier((int) Math.round(base)),
                  score,
                  HeatCalculatorService.tier(rounded),
                  score - base));
        };
    for (Slider s : new Slider[] {veg, pave, built, traffic})
      s.valueProperty().addListener((o, a, b) -> update.run());
    update.run();
  }

  private void add(String name, Slider s) {
    getChildren().add(new HBox(10, new Label(name), s));
  }
}
