package com.uhims.ui;

import java.util.Locale;
import javafx.scene.AccessibleRole;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.shape.ArcType;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

/** A compact, accessible visual readout of measured mean UHI on the dashboard. */
final class HeatSignalDial extends Canvas {
  private static final double DIAMETER = 68;
  private static final double ARC_START = 135;
  private static final double ARC_SWEEP = -270;
  private Double meanUhi;

  HeatSignalDial() {
    super(DIAMETER, DIAMETER);
    setAccessibleRole(AccessibleRole.CANVAS);
    setValue(null);
  }

  void setValue(Double value) {
    meanUhi = value != null && Double.isFinite(value) ? value : null;
    setAccessibleText(
        meanUhi == null
            ? "Mean urban heat island signal unavailable"
            : String.format(
                Locale.ROOT,
                "Measured mean site UHI %.2f degrees Celsius; visual dial is capped at 10 degrees",
                meanUhi));
    drawSignal();
  }

  private void drawSignal() {
    GraphicsContext graphics = getGraphicsContext2D();
    graphics.clearRect(0, 0, DIAMETER, DIAMETER);
    graphics.setLineWidth(6);
    graphics.setLineCap(StrokeLineCap.ROUND);
    graphics.setStroke(Color.rgb(232, 238, 241, 0.13));
    graphics.strokeArc(7, 7, 54, 54, ARC_START, ARC_SWEEP, ArcType.OPEN);

    if (meanUhi != null) {
      graphics.setStroke(signalColor(meanUhi));
      graphics.strokeArc(
          7, 7, 54, 54, ARC_START, ARC_SWEEP * progressFor(meanUhi), ArcType.OPEN);
    }

    graphics.setFill(Color.rgb(232, 238, 241, 0.72));
    graphics.setFont(Font.font("Segoe UI", FontWeight.BOLD, 9));
    graphics.setTextAlign(TextAlignment.CENTER);
    graphics.fillText("UHI", DIAMETER / 2, DIAMETER / 2 + 3);
  }

  static double progressFor(Double value) {
    if (value == null || !Double.isFinite(value)) return 0;
    return Math.max(0, Math.min(1, value / 10));
  }

  private static Color signalColor(double value) {
    if (value < 2) return Color.web("#60d4ad");
    if (value < 4) return Color.web("#f4ca69");
    if (value < 6) return Color.web("#ff8a3d");
    return Color.web("#e8590c");
  }
}
