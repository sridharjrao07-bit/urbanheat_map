package com.uhims.ui;

import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.uhims.dao.LocationDAO;
import com.uhims.dao.ReadingDAO;
import com.uhims.model.HeatAnalysisResult;
import com.uhims.model.Location;
import com.uhims.service.RecommendationEngine;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import javafx.concurrent.Task;
import javafx.scene.web.WebView;

public class MapViewBridge {
  private static final Logger LOGGER = Logger.getLogger(MapViewBridge.class.getName());
  private final WebView view;
  private final Consumer<String> status;
  private final ReadingDAO readingDAO;
  private volatile String pending;
  private volatile boolean ready;

  public MapViewBridge(WebView view, Consumer<String> status, ReadingDAO readingDAO) {
    this.view = view;
    this.status = status;
    this.readingDAO = readingDAO;
    var worker = view.getEngine().getLoadWorker();
    ready = worker.getState() == javafx.concurrent.Worker.State.SUCCEEDED;
    worker
        .stateProperty()
        .addListener(
            (observable, oldState, newState) -> {
              if (newState == javafx.concurrent.Worker.State.SUCCEEDED) {
                ready = true;
                String payload = pending;
                if (payload != null) send(payload);
              }
            });
  }

  public void render(List<HeatAnalysisResult> results) {
    Task<MapData> task =
        new Task<>() {
          @Override
          protected MapData call() {
            Map<Long, LocationDAO.ReferenceDistance> nearest = Map.of();
            String warning = null;
            try {
              nearest = readingDAO.nearestReferences();
            } catch (java.sql.SQLException exception) {
              LOGGER.log(Level.WARNING, "Unable to calculate nearest reference sites", exception);
              warning = "Nearest-reference details are temporarily unavailable.";
            }
            JsonArray points = new JsonArray();
            RecommendationEngine recommendations = new RecommendationEngine();
            for (HeatAnalysisResult result : results) {
              Location location = result.location();
              LocationDAO.ReferenceDistance reference = nearest.get(location.id());
              String nearestLabel =
                  reference == null
                      ? null
                      : reference.name()
                          + " ("
                          + String.format(java.util.Locale.ROOT, "%.2f", reference.distanceKm())
                          + " km straight-line distance)";
              JsonObject point = new JsonObject();
              point.addProperty("id", location.id());
              point.addProperty("name", location.name());
              point.addProperty("lat", location.latitude());
              point.addProperty("lon", location.longitude());
              add(point, "temp", result.temperatureC());
              add(point, "uhi", result.uhi());
              if (result.priority() == null) point.add("priority", JsonNull.INSTANCE);
              else point.addProperty("priority", result.roundedPriority());
              point.addProperty(
                  "zone", location.reference() ? "Reference (baseline)" : result.zone());
              point.addProperty("reference", location.reference());
              point.addProperty("vegetation", location.vegetation());
              point.addProperty("built", location.builtUp());
              point.addProperty("road", location.roadCoverage());
              point.addProperty("traffic", location.traffic());
              if (nearestLabel == null) point.add("nearest", JsonNull.INSTANCE);
              else point.addProperty("nearest", nearestLabel);
              JsonArray advice = new JsonArray();
              recommendations
                  .forSite(location, nearestLabel)
                  .forEach(item -> advice.add(item.text() + " — " + item.trigger()));
              point.add("recommendations", advice);
              points.add(point);
            }
            return new MapData(points.toString(), warning);
          }
        };
    task.setOnSucceeded(
        event -> {
          MapData data = task.getValue();
          pending = data.payload();
          if (ready) send(pending);
          if (data.warning() != null) status.accept(data.warning());
        });
    task.setOnFailed(
        event -> {
          LOGGER.log(Level.WARNING, "Unable to prepare map points", task.getException());
          status.accept("Map details could not be prepared. Reload the dashboard and try again.");
        });
    UiExecutor.execute(task);
  }

  private static void add(JsonObject point, String key, Double value) {
    if (value == null) point.add(key, JsonNull.INSTANCE);
    else point.addProperty(key, value);
  }

  private void send(String payload) {
    javafx.application.Platform.runLater(
        () ->
            view.getEngine()
                .executeScript("if(window.setHeatPoints) setHeatPoints(" + payload + ")"));
  }

  private record MapData(String payload, String warning) {}
}
