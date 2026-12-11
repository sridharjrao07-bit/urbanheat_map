package com.uhims.ui;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.uhims.dao.LocationDAO;
import com.uhims.dao.ReadingDAO;
import com.uhims.model.HeatAnalysisResult;
import com.uhims.model.Location;
import com.uhims.service.RecommendationEngine;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.scene.web.WebView;
import netscape.javascript.JSObject;

public class MapViewBridge {
  private static final Logger LOGGER = Logger.getLogger(MapViewBridge.class.getName());
  private static final Gson GSON = new Gson();
  private final WebView view;
  private final Consumer<String> status;
  private final ReadingDAO readingDAO;
  private final Consumer<Long> onSiteSelected;
  private final Consumer<String> onWardHovered;
  private volatile String pending;
  private volatile boolean ready;
  private volatile JSObject window;
  private final Map<Long, double[]> siteCoords = new HashMap<>();

  public MapViewBridge(
      WebView view,
      Consumer<String> status,
      ReadingDAO readingDAO,
      Consumer<Long> onSiteSelected,
      Consumer<String> onWardHovered) {
    this.view = view;
    this.status = status;
    this.readingDAO = readingDAO;
    this.onSiteSelected = onSiteSelected;
    this.onWardHovered = onWardHovered;
    var worker = view.getEngine().getLoadWorker();
    ready = worker.getState() == javafx.concurrent.Worker.State.SUCCEEDED;
    worker
        .stateProperty()
        .addListener(
            (observable, oldState, newState) -> {
              if (newState == javafx.concurrent.Worker.State.SUCCEEDED) {
                ready = true;
                setupBridge();
                String payload = pending;
                if (payload != null) send(payload);
              }
            });
    if (ready) setupBridge();
  }

  /** Exposes a Java gateway to the page so map clicks can drive the JavaFX inspector. */
  private void setupBridge() {
    window = (JSObject) view.getEngine().executeScript("window");
    window.setMember("uhimsBridge", new BridgeGateway());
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
          for (HeatAnalysisResult result : results) {
            siteCoords.put(
                result.location().id(),
                new double[] {result.location().latitude(), result.location().longitude()});
          }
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

  /** Java -> JS: pan the map to a site and highlight its marker. */
  public void panToSite(long id, double lat, double lon) {
    siteCoords.put(id, new double[] {lat, lon});
    String script =
        String.format(
            java.util.Locale.ROOT,
            "if(window.panToSite) window.panToSite(%d, %s, %s)",
            id,
            Double.toString(lat),
            Double.toString(lon));
    sendScript(script);
  }

  /** Java -> JS: highlight a ward by name. */
  public void highlightWard(String name) {
    if (name == null || name.isBlank()) return;
    sendScript("if(window.highlightWard) window.highlightWard(" + GSON.toJson(name) + ")");
  }

  private static void add(JsonObject point, String key, Double value) {
    if (value == null) point.add(key, JsonNull.INSTANCE);
    else point.addProperty(key, value);
  }

  private void send(String payload) {
    Platform.runLater(
        () ->
            view.getEngine()
                .executeScript("if(window.setHeatPoints) setHeatPoints(" + payload + ")"));
  }

  private void sendScript(String script) {
    Platform.runLater(() -> view.getEngine().executeScript(script));
  }

  private record MapData(String payload, String warning) {}

  /** Gateway called from JavaScript: map/site/ward interactions drive the JavaFX UI. */
  public class BridgeGateway {
    public void siteSelected(long id) {
      Platform.runLater(() -> onSiteSelected.accept(id));
    }

    public void wardHovered(String name) {
      Platform.runLater(() -> onWardHovered.accept(name));
    }
  }
}
