package com.uhims.dao;

import com.uhims.model.AreaType;
import com.uhims.model.Location;
import com.uhims.model.ReadingSource;
import com.uhims.model.TemperatureReading;
import com.uhims.service.HeatCalculatorService;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class ReadingDAO implements ReadingWriter {
  private final ConnectionProvider connectionProvider;

  public ReadingDAO() {
    this(ConnectionProvider.applicationDefault());
  }

  public ReadingDAO(ConnectionProvider connectionProvider) {
    this.connectionProvider = java.util.Objects.requireNonNull(connectionProvider);
  }

  private static final ZoneId ZONE = HeatCalculatorService.ZONE;
  private static final String INSERT_READING =
      """
            INSERT INTO public.temperature_readings(location_id, temperature_c, recorded_at, time_slot, source, model_grid_cell)
            VALUES (?, ?, ?, ?::public.reading_time_slot, ?::public.reading_source, ?)
            ON CONFLICT (location_id, recorded_at) DO NOTHING
            """;

  public LocalDate latestDate() throws SQLException {
    String sql =
        """
                SELECT max(CASE WHEN (recorded_at AT TIME ZONE 'Asia/Kolkata')::time < TIME '06:00'
                                THEN (recorded_at AT TIME ZONE 'Asia/Kolkata')::date - 1
                                ELSE (recorded_at AT TIME ZONE 'Asia/Kolkata')::date END)
                FROM public.temperature_readings r
                JOIN public.locations l USING (location_id)
                WHERE l.archived_at IS NULL
                  AND r.temperature_c BETWEEN -10 AND 60 AND r.recorded_at <= now()
                """;
    try (Connection connection = connectionProvider.open();
        PreparedStatement statement = connection.prepareStatement(sql);
        ResultSet result = statement.executeQuery()) {
      return result.next() && result.getDate(1) != null ? result.getDate(1).toLocalDate() : null;
    }
  }

  /**
   * Loads readings for the selected local date and only the most recent prior reading per reference
   * site.
   */
  public List<HeatCalculatorService.Site> allSites(LocalDate date) throws SQLException {
    LocalDate selected = date == null ? LocalDate.now(ZONE) : date;
    Instant start = selected.atStartOfDay(ZONE).toInstant();
    Instant end =
        selected.plusDays(1).atTime(java.time.LocalTime.of(6, 0)).atZone(ZONE).toInstant();
    String sql =
        """
                SELECT l.location_id, l.code, l.name, l.latitude, l.longitude, l.area_type::text,
                       l.is_reference, l.vegetation_pct, l.built_up_pct, l.road_coverage_pct,
                       l.traffic_density, r.temperature_c, r.recorded_at, r.source::text,
                       r.model_grid_cell
                FROM public.locations l
                LEFT JOIN public.temperature_readings r ON r.location_id = l.location_id
                  AND r.temperature_c BETWEEN -10 AND 60 AND r.recorded_at <= now()
                  AND (r.recorded_at >= ? AND r.recorded_at < ?
                    OR (l.is_reference AND r.recorded_at = (
                      SELECT max(prior.recorded_at)
                      FROM public.temperature_readings prior
                      WHERE prior.location_id = l.location_id AND prior.recorded_at < ?
                        AND prior.source::text <> 'Open-Meteo API'
                        AND prior.temperature_c BETWEEN -10 AND 60 AND prior.recorded_at <= now()
                    )))
                WHERE l.archived_at IS NULL
                ORDER BY l.name, r.recorded_at
                """;
    Map<Long, Location> locations = new HashMap<>();
    Map<Long, List<TemperatureReading>> readings = new HashMap<>();
    try (Connection connection = connectionProvider.open();
        PreparedStatement statement = connection.prepareStatement(sql)) {
      statement.setTimestamp(1, Timestamp.from(start));
      statement.setTimestamp(2, Timestamp.from(end));
      statement.setTimestamp(3, Timestamp.from(start));
      try (ResultSet result = statement.executeQuery()) {
        while (result.next()) {
          long locationId = result.getLong(1);
          if (!locations.containsKey(locationId)) locations.put(locationId, readLocation(result));
          double temperature = result.getDouble(12);
          if (!result.wasNull()) {
            readings
                .computeIfAbsent(locationId, ignored -> new ArrayList<>())
                .add(
                    new TemperatureReading(
                        locationId,
                        temperature,
                        result.getTimestamp(13).toInstant(),
                        ReadingSource.fromLabel(result.getString(14)),
                        result.getString(15)));
          }
        }
      }
    }
    return locations.values().stream()
        .map(
            location ->
                new HeatCalculatorService.Site(
                    location, List.copyOf(readings.getOrDefault(location.id(), List.of()))))
        .sorted((left, right) -> left.location().name().compareTo(right.location().name()))
        .toList();
  }

  private Location readLocation(ResultSet result) throws SQLException {
    return new Location(
        result.getLong(1),
        result.getString(2),
        result.getString(3),
        result.getDouble(4),
        result.getDouble(5),
        AreaType.fromLabel(result.getString(6)),
        result.getBoolean(7),
        result.getDouble(8),
        result.getDouble(9),
        result.getDouble(10),
        result.getDouble(11));
  }

  @Override
  public int add(TemperatureReading reading) throws SQLException {
    try (Connection connection = connectionProvider.open();
        PreparedStatement statement = connection.prepareStatement(INSERT_READING)) {
      bindReading(statement, reading);
      return statement.executeUpdate();
    }
  }

  @Override
  public int addAll(List<TemperatureReading> readings) throws SQLException {
    if (readings.isEmpty()) return 0;
    try (Connection connection = connectionProvider.open()) {
      connection.setAutoCommit(false);
      try (PreparedStatement statement = connection.prepareStatement(INSERT_READING)) {
        int inserted = 0;
        int pending = 0;
        for (TemperatureReading reading : readings) {
          bindReading(statement, reading);
          statement.addBatch();
          if (++pending == 500) {
            inserted += countInserted(statement.executeBatch());
            pending = 0;
          }
        }
        if (pending > 0) inserted += countInserted(statement.executeBatch());
        connection.commit();
        return inserted;
      } catch (SQLException e) {
        connection.rollback();
        throw e;
      }
    }
  }

  private void bindReading(PreparedStatement statement, TemperatureReading reading)
      throws SQLException {
    statement.setLong(1, reading.locationId());
    statement.setDouble(2, reading.temperatureC());
    statement.setTimestamp(3, Timestamp.from(reading.recordedAt()));
    statement.setString(
        4, HeatCalculatorService.Slot.at(reading.recordedAt().atZone(ZONE).toLocalTime()).name());
    statement.setString(5, reading.source().label());
    statement.setString(6, reading.modelGridCell());
  }

  private int countInserted(int[] counts) {
    int inserted = 0;
    for (int count : counts) {
      if (count == 1 || count == Statement.SUCCESS_NO_INFO) inserted++;
    }
    return inserted;
  }

  public Map<Long, LocationDAO.ReferenceDistance> nearestReferences() throws SQLException {
    String sql =
        """
                SELECT site.location_id, nearest.location_id, nearest.name,
                       ST_Distance(site.geom, nearest.geom) / 1000.0 AS distance_km
                FROM public.locations site
                CROSS JOIN LATERAL (
                  SELECT reference.location_id, reference.name, reference.geom
                  FROM public.locations reference
                  WHERE reference.is_reference AND reference.archived_at IS NULL
                    AND reference.location_id <> site.location_id
                  ORDER BY ST_Distance(site.geom, reference.geom)
                  LIMIT 1
                ) nearest
                WHERE site.archived_at IS NULL
                """;
    Map<Long, LocationDAO.ReferenceDistance> nearest = new HashMap<>();
    try (Connection connection = connectionProvider.open();
        PreparedStatement statement = connection.prepareStatement(sql);
        ResultSet result = statement.executeQuery()) {
      while (result.next()) {
        nearest.put(
            result.getLong(1),
            new LocationDAO.ReferenceDistance(
                result.getLong(2), result.getString(3), result.getDouble(4)));
      }
    }
    return nearest;
  }

  public List<String[]> exportRows() throws SQLException {
    String sql =
        """
                SELECT l.code, r.recorded_at, r.temperature_c, r.source::text, r.model_grid_cell
                FROM public.temperature_readings r
                JOIN public.locations l USING (location_id)
                WHERE l.archived_at IS NULL
                  AND r.temperature_c BETWEEN -10 AND 60 AND r.recorded_at <= now()
                ORDER BY r.recorded_at, l.code
                """;
    try (Connection connection = connectionProvider.open();
        PreparedStatement statement = connection.prepareStatement(sql);
        ResultSet result = statement.executeQuery()) {
      List<String[]> rows = new ArrayList<>();
      while (result.next()) {
        rows.add(
            new String[] {
              result.getString(1),
              result.getTimestamp(2).toInstant().toString(),
              Double.toString(result.getDouble(3)),
              result.getString(4),
              result.getString(5)
            });
      }
      return rows;
    }
  }
}
