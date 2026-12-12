package com.uhims.api.weather;

import com.uhims.dao.LocationDAO;
import com.uhims.model.Location;
import com.uhims.model.ReadingSource;
import com.uhims.model.TemperatureReading;
import com.uhims.service.WeatherApiService;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Background, non-blocking refresh of modeled Open-Meteo context for current database sites. */
public class WeatherRefreshService {
  private static final Logger LOG = Logger.getLogger(WeatherRefreshService.class.getName());
  private static final long REFRESH_INTERVAL_SECONDS = 10 * 60;

  @FunctionalInterface
  public interface LocationSupplier {
    List<Location> get() throws SQLException;
  }

  public record WeatherResult(
      long locationId, String name, Double temperatureC, String modelGridCell, String error) {}

  private final WeatherApiService api;
  private final LocationSupplier locations;
  private final ScheduledExecutorService scheduler;
  private final Map<Long, WeatherResult> cache = new ConcurrentHashMap<>();
  private volatile Instant lastFetch;
  private volatile boolean fetching;

  public WeatherRefreshService() {
    this(true);
  }

  public WeatherRefreshService(boolean startBackgroundServices) {
    this(startBackgroundServices, () -> new LocationDAO().all(), new WeatherApiService());
  }

  WeatherRefreshService(
      boolean startBackgroundServices, LocationSupplier locations, WeatherApiService api) {
    this.locations = locations;
    this.api = api;
    if (startBackgroundServices) {
      this.scheduler =
          Executors.newSingleThreadScheduledExecutor(
              runnable -> {
                Thread thread = new Thread(runnable, "uhims-weather-refresh");
                thread.setDaemon(true);
                return thread;
              });
      this.scheduler.scheduleAtFixedRate(
          this::refreshNow, 0, REFRESH_INTERVAL_SECONDS, TimeUnit.SECONDS);
    } else {
      this.scheduler = null;
    }
  }

  public WeatherResult getCached(long locationId) {
    return cache.get(locationId);
  }

  public List<WeatherResult> getAllCached() {
    return new ArrayList<>(cache.values());
  }

  public boolean isFetching() {
    return fetching;
  }

  public Instant lastFetch() {
    return lastFetch;
  }

  /** Triggers an immediate background refresh (non-blocking). */
  public void refresh() {
    if (scheduler != null) scheduler.execute(this::refreshNow);
  }

  public void shutdown() {
    if (scheduler == null) return;
    scheduler.shutdown();
    try {
      if (!scheduler.awaitTermination(5, TimeUnit.SECONDS)) scheduler.shutdownNow();
    } catch (InterruptedException e) {
      scheduler.shutdownNow();
      Thread.currentThread().interrupt();
    }
  }

  void refreshNow() {
    if (fetching) return;
    fetching = true;
    try {
      List<Location> currentSites = locations.get();
      List<WeatherApiService.Result> results = api.fetch(currentSites);
      boolean anySuccess = false;
      for (WeatherApiService.Result result : results) {
        // Never replace a last-known-good temperature with an error result.
        if (result.reading() == null) continue;
        anySuccess = true;
        WeatherResult converted =
            new WeatherResult(
                result.location().id(),
                result.location().name(),
                result.reading().temperatureC(),
                result.modelGridCell(),
                result.error());
        cache.put(converted.locationId(), converted);
      }
      if (anySuccess) lastFetch = Instant.now();
    } catch (SQLException | RuntimeException exception) {
      // Keep the previous cache on DB/network failure; never fabricate default sites.
      LOG.log(Level.WARNING, "Weather background refresh failed", exception);
    } finally {
      fetching = false;
    }
  }

  /** Converts a cached weather result to a TemperatureReading for context display only. */
  public TemperatureReading toContextReading(WeatherResult result) {
    if (result.temperatureC() == null || result.modelGridCell() == null) return null;
    return new TemperatureReading(
        result.locationId(),
        result.temperatureC(),
        Instant.now(),
        ReadingSource.OPEN_METEO_API,
        result.modelGridCell());
  }
}
