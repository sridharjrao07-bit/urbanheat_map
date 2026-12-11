package com.uhims.api.weather;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.uhims.model.Location;
import com.uhims.model.ReadingSource;
import com.uhims.model.TemperatureReading;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Background, non-blocking fetch of modeled Open-Meteo air temperature for monitored sites.
 *
 * <p>Results are cached and served as *context only* — they never enter measured UHI arithmetic.
 * Runs on a bounded single-thread scheduler with strict connect/read timeouts (≤5s) and graceful
 * offline fallback. Safe to call from the HTTP handler without blocking the request thread.
 */
public class WeatherRefreshService {
  private static final Logger LOGGER = Logger.getLogger(WeatherRefreshService.class.getName());
  private static final Duration FETCH_TIMEOUT = Duration.ofSeconds(5);
  private static final long REFRESH_INTERVAL_SECONDS = 10 * 60; // 10 minutes

  private final HttpClient client;
  private final ScheduledExecutorService scheduler;
  private final Map<Long, WeatherResult> cache = new ConcurrentHashMap<>();
  private volatile Instant lastFetch = null;
  private volatile boolean fetching = false;

  public record WeatherResult(
      long locationId, String name, Double temperatureC, String modelGridCell, String error) {}

  public WeatherRefreshService() {
    this.client = HttpClient.newBuilder().connectTimeout(FETCH_TIMEOUT).build();
    this.scheduler =
        Executors.newSingleThreadScheduledExecutor(
            r -> {
              Thread t = new Thread(r, "uhims-weather-refresh");
              t.setDaemon(true);
              return t;
            });
    this.scheduler.scheduleAtFixedRate(
        this::refreshNow, 0, REFRESH_INTERVAL_SECONDS, TimeUnit.SECONDS);
  }

  /** Returns the cached result for a site, or null if none has been fetched yet. */
  public WeatherResult getCached(long locationId) {
    return cache.get(locationId);
  }

  public java.util.List<WeatherResult> getAllCached() {
    return new ArrayList<>(cache.values());
  }

  /** Returns whether a background refresh is currently in flight. */
  public boolean isFetching() {
    return fetching;
  }

  public Instant lastFetch() {
    return lastFetch;
  }

  /** Triggers an immediate background refresh (non-blocking). Safe to call repeatedly. */
  public void refresh() {
    scheduler.execute(this::refreshNow);
  }

  public void shutdown() {
    scheduler.shutdown();
    try {
      if (!scheduler.awaitTermination(5, TimeUnit.SECONDS)) {
        scheduler.shutdownNow();
      }
    } catch (InterruptedException e) {
      scheduler.shutdownNow();
      Thread.currentThread().interrupt();
    }
  }

  private void refreshNow() {
    if (fetching) return;
    fetching = true;
    try {
      // Bootstrap locations from a small default Bengaluru set when no DB is available.
      List<Location> locations = defaultLocations();
      List<WeatherResult> results = fetch(locations);
      for (WeatherResult r : results) cache.put(r.locationId(), r);
      lastFetch = Instant.now();
    } catch (Throwable t) {
      LOGGER.log(Level.WARNING, "Weather background refresh failed", t);
    } finally {
      fetching = false;
    }
  }

  private List<WeatherResult> fetch(List<Location> locations) {
    if (locations.isEmpty()) return List.of();
    try {
      String latitudes =
          locations.stream()
              .map(l -> Double.toString(l.latitude()))
              .collect(java.util.stream.Collectors.joining(","));
      String longitudes =
          locations.stream()
              .map(l -> Double.toString(l.longitude()))
              .collect(java.util.stream.Collectors.joining(","));
      String url =
          "https://api.open-meteo.com/v1/forecast?latitude="
              + latitudes
              + "&longitude="
              + longitudes
              + "&current=temperature_2m&timezone=UTC";
      HttpRequest request =
          HttpRequest.newBuilder(URI.create(url))
              .timeout(FETCH_TIMEOUT)
              .header(
                  "User-Agent",
                  "urbanheat_map/1.0 (+https://github.com/sridharjrao07-bit/urbanheat_map)")
              .GET()
              .build();
      HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
      if (response.statusCode() != 200) {
        throw new IllegalStateException("Weather API HTTP " + response.statusCode());
      }
      JsonElement body = JsonParser.parseString(response.body());
      List<JsonObject> responses = new ArrayList<>();
      if (body.isJsonArray())
        body.getAsJsonArray().forEach(item -> responses.add(item.getAsJsonObject()));
      else responses.add(body.getAsJsonObject());
      if (responses.size() != locations.size()) {
        throw new IllegalStateException("Weather service returned unexpected location count.");
      }
      List<WeatherResult> results = new ArrayList<>();
      for (int i = 0; i < locations.size(); i++) {
        results.add(parseResult(locations.get(i), responses.get(i)));
      }
      return List.copyOf(results);
    } catch (java.io.IOException | InterruptedException | RuntimeException exception) {
      String message = exception.getMessage();
      String reason = message == null || message.isBlank() ? "Weather API request failed" : message;
      LOGGER.log(Level.WARNING, "Weather API batch request failed: " + reason, exception);
      if (exception instanceof InterruptedException) Thread.currentThread().interrupt();
      return locations.stream()
          .map(l -> new WeatherResult(l.id(), l.name(), null, null, reason))
          .toList();
    }
  }

  private WeatherResult parseResult(Location location, JsonObject response) {
    try {
      JsonObject current = response.getAsJsonObject("current");
      double temperature = current.get("temperature_2m").getAsDouble();
      Instant recordedAt =
          LocalDateTime.parse(current.get("time").getAsString()).toInstant(ZoneOffset.UTC);
      String gridCell =
          response.get("latitude").getAsString() + "," + response.get("longitude").getAsString();
      return new WeatherResult(location.id(), location.name(), temperature, gridCell, null);
    } catch (RuntimeException exception) {
      return new WeatherResult(
          location.id(), location.name(), null, null, "Weather response was incomplete");
    }
  }

  private static List<Location> defaultLocations() {
    return List.of(
        new Location(
            1, "LOC001", "Cubbon Park", 12.9763, 77.5929, "Green/Reference", true, 72, 8, 5, 18),
        new Location(
            2, "LOC002", "Lalbagh", 12.9507, 77.5848, "Green/Reference", true, 68, 10, 6, 22),
        new Location(3, "LOC003", "Majestic", 12.9767, 77.5713, "Commercial", false, 8, 60, 24, 92),
        new Location(
            4,
            "LOC004",
            "Commercial Street",
            12.9831,
            77.6090,
            "Commercial",
            false,
            10,
            63,
            20,
            82),
        new Location(
            5, "LOC005", "Whitefield", 12.9698, 77.7500, "IT Corridor", false, 16, 56, 18, 76),
        new Location(
            6, "LOC006", "Electronic City", 12.8452, 77.6602, "IT Corridor", false, 19, 54, 17, 72),
        new Location(
            7, "LOC007", "Jayanagar", 12.9250, 77.5838, "Residential", false, 28, 43, 15, 54),
        new Location(
            8, "LOC008", "Koramangala", 12.9352, 77.6245, "Residential", false, 18, 57, 18, 70),
        new Location(
            9,
            "LOC009",
            "Peenya Industrial Area",
            13.0329,
            77.5273,
            "Industrial",
            false,
            12,
            61,
            20,
            78),
        new Location(
            10, "LOC010", "Hebbal", 13.0358, 77.5970, "Residential", false, 31, 41, 14, 48));
  }

  /** Converts a cached weather result to a TemperatureReading for context display only. */
  public TemperatureReading toContextReading(WeatherResult r) {
    if (r.temperatureC() == null || r.modelGridCell() == null) return null;
    return new TemperatureReading(
        r.locationId(),
        r.temperatureC(),
        Instant.now(),
        ReadingSource.OPEN_METEO_API,
        r.modelGridCell());
  }
}
