package com.uhims.dao;

import com.uhims.model.AreaType;
import com.uhims.model.Location;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class LocationDAO {
  private final ConnectionProvider connectionProvider;

  public LocationDAO() {
    this(ConnectionProvider.applicationDefault());
  }

  public LocationDAO(ConnectionProvider connectionProvider) {
    this.connectionProvider = java.util.Objects.requireNonNull(connectionProvider);
  }

  public List<Location> all() throws SQLException {
    String sql =
        """
                SELECT location_id, code, name, latitude, longitude, area_type::text, is_reference,
                       vegetation_pct, built_up_pct, road_coverage_pct, traffic_density
                FROM public.locations WHERE archived_at IS NULL ORDER BY name
                """;
    try (Connection connection = connectionProvider.open();
        PreparedStatement statement = connection.prepareStatement(sql);
        ResultSet result = statement.executeQuery()) {
      List<Location> locations = new ArrayList<>();
      while (result.next()) locations.add(read(result));
      return locations;
    }
  }

  /** Fetches one active location without loading every location or reading history. */
  public Optional<Location> findById(long locationId) throws SQLException {
    String sql =
        """
                SELECT location_id, code, name, latitude, longitude, area_type::text, is_reference,
                       vegetation_pct, built_up_pct, road_coverage_pct, traffic_density
                FROM public.locations WHERE location_id = ? AND archived_at IS NULL
                """;
    try (Connection connection = connectionProvider.open();
        PreparedStatement statement = connection.prepareStatement(sql)) {
      statement.setLong(1, locationId);
      try (ResultSet result = statement.executeQuery()) {
        return result.next() ? Optional.of(read(result)) : Optional.empty();
      }
    }
  }

  public Optional<ReferenceDistance> nearestReference(long locationId) throws SQLException {
    String sql =
        """
                SELECT reference.location_id, reference.name,
                       ST_Distance(site.geom, reference.geom) / 1000.0 AS distance_km
                FROM public.locations site
                CROSS JOIN LATERAL (
                  SELECT candidate.location_id, candidate.name, candidate.geom
                  FROM public.locations candidate
                  WHERE candidate.is_reference AND candidate.archived_at IS NULL
                    AND candidate.location_id <> site.location_id
                  ORDER BY site.geom <-> candidate.geom
                  LIMIT 1
                ) reference
                WHERE site.location_id = ? AND site.archived_at IS NULL
                """;
    try (Connection connection = connectionProvider.open();
        PreparedStatement statement = connection.prepareStatement(sql)) {
      statement.setLong(1, locationId);
      try (ResultSet result = statement.executeQuery()) {
        if (!result.next()) return Optional.empty();
        return Optional.of(
            new ReferenceDistance(result.getLong(1), result.getString(2), result.getDouble(3)));
      }
    }
  }

  public record ReferenceDistance(long locationId, String name, double distanceKm) {}

  private Location read(ResultSet result) throws SQLException {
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

  public int save(Location location) throws SQLException {
    location.validate();
    boolean insert = location.id() == 0;
    String sql =
        insert
            ? """
                  INSERT INTO public.locations(code, name, latitude, longitude, area_type, is_reference,
                      vegetation_pct, built_up_pct, road_coverage_pct, traffic_density)
                  VALUES (?, ?, ?, ?, ?::public.location_area_type, ?, ?, ?, ?, ?)
                  """
            : """
                  UPDATE public.locations SET code=?, name=?, latitude=?, longitude=?,
                      area_type=?::public.location_area_type, is_reference=?, vegetation_pct=?,
                      built_up_pct=?, road_coverage_pct=?, traffic_density=?
                  WHERE location_id=? AND archived_at IS NULL
                  """;
    try (Connection connection = connectionProvider.open();
        PreparedStatement statement = connection.prepareStatement(sql)) {
      statement.setString(1, location.code());
      statement.setString(2, location.name());
      statement.setDouble(3, location.latitude());
      statement.setDouble(4, location.longitude());
      statement.setString(5, location.areaType().label());
      statement.setBoolean(6, location.reference());
      statement.setDouble(7, location.vegetation());
      statement.setDouble(8, location.builtUp());
      statement.setDouble(9, location.roadCoverage());
      statement.setDouble(10, location.traffic());
      if (!insert) statement.setLong(11, location.id());
      return statement.executeUpdate();
    }
  }

  public void archive(long id) throws SQLException {
    try (Connection connection = connectionProvider.open();
        PreparedStatement statement =
            connection.prepareStatement(
                "UPDATE public.locations SET archived_at = now() "
                    + "WHERE location_id=? AND archived_at IS NULL")) {
      statement.setLong(1, id);
      statement.executeUpdate();
    }
  }

  /** Compatibility method; locations are archived, never physically deleted. */
  public void delete(long id) throws SQLException {
    archive(id);
  }
}
