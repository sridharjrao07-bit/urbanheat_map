package com.uhims.api.weather;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.uhims.model.Location;
import com.uhims.model.TemperatureReading;
import com.uhims.service.WeatherApiService;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class WeatherRefreshServiceTest {
  private Location site(long id) {
    return new Location(
        id, "LOC" + id, "Site " + id, 12.97, 77.59, "Commercial", false, 20, 50, 15, 60);
  }

  @Test
  void chunksWeatherRequestsIntoGroupsOfFifty() {
    List<Location> sites = new ArrayList<>();
    for (long id = 1; id <= 120; id++) sites.add(site(id));
    List<List<Location>> chunks = WeatherApiService.chunksOf(sites, 50);
    assertEquals(3, chunks.size());
    assertEquals(50, chunks.get(0).size());
    assertEquals(50, chunks.get(1).size());
    assertEquals(20, chunks.get(2).size());
  }

  @Test
  void failedRefreshDoesNotOverwriteLastGoodTemperature() {
    Location first = site(1);
    Location second = site(2);
    List<Location> sites = List.of(first, second);
    var responses = new ArrayDeque<List<WeatherApiService.Result>>();
    responses.add(
        List.of(
            new WeatherApiService.Result(
                first,
                new TemperatureReading(1, 29.5, Instant.now(), "Open-Meteo API"),
                null,
                "grid-a"),
            new WeatherApiService.Result(second, null, "timeout")));
    responses.add(List.of(new WeatherApiService.Result(first, null, "offline")));
    WeatherApiService fakeApi =
        new WeatherApiService() {
          @Override
          public List<Result> fetch(List<Location> locations) {
            return responses.removeFirst();
          }
        };
    WeatherRefreshService service = new WeatherRefreshService(false, () -> sites, fakeApi);

    service.refreshNow();
    assertEquals(29.5, service.getCached(1).temperatureC());
    assertNull(service.getCached(2), "Errors must not create temperature entries");
    Instant firstSuccess = service.lastFetch();
    assertNotNull(firstSuccess);

    service.refreshNow();
    assertEquals(
        29.5, service.getCached(1).temperatureC(), "Good data must survive an offline refresh");
    assertEquals(
        firstSuccess, service.lastFetch(), "A fully failed refresh must not advance lastFetch");
    service.shutdown();
  }
}
