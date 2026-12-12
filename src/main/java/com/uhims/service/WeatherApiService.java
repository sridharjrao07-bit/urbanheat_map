package com.uhims.service;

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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;

public class WeatherApiService {
  private static final Logger LOGGER = Logger.getLogger(WeatherApiService.class.getName());

  public record Result(
      Location location, TemperatureReading reading, String error, String modelGridCell) {
    public Result(Location location, TemperatureReading reading, String error) {
      this(location, reading, error, null);
    }
  }

  private static final Duration FETCH_TIMEOUT = Duration.ofSeconds(5);

  private final HttpClient client = HttpClient.newBuilder().connectTimeout(FETCH_TIMEOUT).build();

  public static long successCount(List<Result> results) {
    return results.stream().filter(result -> result.reading() != null).count();
  }

  /** Lists monitor sites that Open-Meteo resolved to the same model grid cell. */
  public static List<String> sharedGridWarnings(List<Result> results) {
    Map<String, List<String>> byCell = new LinkedHashMap<>();
    results.stream()
        .filter(result -> result.modelGridCell() != null)
        .forEach(
            result ->
                byCell
                    .computeIfAbsent(result.modelGridCell(), ignored -> new ArrayList<>())
                    .add(result.location().name()));
    return byCell.entrySet().stream()
        .filter(entry -> entry.getValue().size() > 1)
        .map(
            entry ->
                String.join(", ", entry.getValue())
                    + " share Open-Meteo grid cell "
                    + entry.getKey()
                    + "; their modeled readings are not independent site-level observations.")
        .toList();
  }

  public List<Result> fetch(List<Location> locations) {
    if (locations.isEmpty()) return List.of();
    List<Result> allResults = new ArrayList<>();
    for (List<Location> chunk : chunksOf(locations, 50)) {
      allResults.addAll(fetchChunk(chunk));
    }
    return List.copyOf(allResults);
  }

  public static List<List<Location>> chunksOf(List<Location> locations, int chunkSize) {
    if (chunkSize < 1) throw new IllegalArgumentException("Chunk size must be positive");
    List<List<Location>> chunks = new ArrayList<>();
    for (int start = 0; start < locations.size(); start += chunkSize) {
      chunks.add(locations.subList(start, Math.min(locations.size(), start + chunkSize)));
    }
    return chunks;
  }

  private List<Result> fetchChunk(List<Location> locations) {
    try {
      String latitudes =
          locations.stream()
              .map(location -> Double.toString(location.latitude()))
              .collect(Collectors.joining(","));
      String longitudes =
          locations.stream()
              .map(location -> Double.toString(location.longitude()))
              .collect(Collectors.joining(","));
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
      HttpResponse<String> response = sendWithRetry(request);
      if (response.statusCode() != 200)
        throw new IllegalStateException("Weather API HTTP " + response.statusCode());
      JsonElement body = JsonParser.parseString(response.body());
      List<JsonObject> responses = new ArrayList<>();
      if (body.isJsonArray())
        body.getAsJsonArray().forEach(item -> responses.add(item.getAsJsonObject()));
      else responses.add(body.getAsJsonObject());
      if (responses.size() != locations.size()) {
        throw new IllegalStateException(
            "The weather service returned an unexpected number of locations.");
      }
      List<Result> results = new ArrayList<>();
      for (int responseIndex = 0; responseIndex < locations.size(); responseIndex++)
        results.add(parseResult(locations.get(responseIndex), responses.get(responseIndex)));
      return List.copyOf(results);
    } catch (java.io.IOException | InterruptedException | RuntimeException exception) {
      String message = exception.getMessage();
      String reason = message == null || message.isBlank() ? "Weather API request failed" : message;
      LOGGER.log(Level.WARNING, "Weather API batch request failed: " + reason, exception);
      if (exception instanceof InterruptedException) Thread.currentThread().interrupt();
      return locations.stream().map(location -> new Result(location, null, reason)).toList();
    }
  }

  private HttpResponse<String> sendWithRetry(HttpRequest request)
      throws java.io.IOException, InterruptedException {
    java.io.IOException lastIoException = null;
    for (int attempt = 0; attempt < 3; attempt++) {
      try {
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() == 429 || response.statusCode() >= 500) {
          if (attempt < 2) {
            Thread.sleep(250L << attempt);
            continue;
          }
        }
        return response;
      } catch (java.io.IOException exception) {
        lastIoException = exception;
        if (attempt == 2) throw exception;
        Thread.sleep(250L << attempt);
      }
    }
    throw lastIoException == null
        ? new java.io.IOException("Weather API retry limit reached")
        : lastIoException;
  }

  private Result parseResult(Location location, JsonObject response) {
    try {
      JsonObject current = response.getAsJsonObject("current");
      double temperature = current.get("temperature_2m").getAsDouble();
      Instant recordedAt =
          LocalDateTime.parse(current.get("time").getAsString()).toInstant(ZoneOffset.UTC);
      String gridCell =
          response.get("latitude").getAsString() + "," + response.get("longitude").getAsString();
      return new Result(
          location,
          new TemperatureReading(
              location.id(), temperature, recordedAt, ReadingSource.OPEN_METEO_API, gridCell),
          null,
          gridCell);
    } catch (RuntimeException exception) {
      return new Result(location, null, "Weather response was incomplete", null);
    }
  }
}
