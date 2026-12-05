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
import java.util.stream.Collectors;

public class WeatherApiService {
  public record Result(
      Location location, TemperatureReading reading, String error, String modelGridCell) {
    public Result(Location location, TemperatureReading reading, String error) {
      this(location, reading, error, null);
    }
  }

  private final HttpClient client =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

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
          HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(20)).GET().build();
      HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
      if (response.statusCode() != 200)
        throw new IllegalStateException("HTTP " + response.statusCode());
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
      String reason =
          exception instanceof InterruptedException
              ? "Request interrupted"
              : "Weather service unavailable";
      if (exception instanceof InterruptedException) Thread.currentThread().interrupt();
      return locations.stream().map(location -> new Result(location, null, reason)).toList();
    }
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
