package com.uhims.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.uhims.config.DatabaseConnection;
import com.uhims.model.TemperatureReading;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/** Supabase/PostGIS integration checks. Writes are separately opt-in. */
class SupabaseIntegrationTest {
  @Test
  void schemaSeedAdminAndSpatialLookupAreAvailable() throws Exception {
    assumeTrue(
        Boolean.getBoolean("uhims.supabase.integration"),
        "Set -Duhims.supabase.integration=true to run against a configured Supabase project");
    assumeTrue(
        Files.isRegularFile(Path.of(".env")) || System.getenv("SUPABASE_DB_URL") != null,
        "No local Supabase configuration is present");
    try (var c = DatabaseConnection.open()) {
      assertTrue(
          count(c, "SELECT count(*) FROM public.locations") >= 10,
          "Expected the ten seeded monitored sites");
      assertTrue(
          count(c, "SELECT count(*) FROM public.temperature_readings") >= 30,
          "Expected the illustrative sample readings");
      assertTrue(
          count(c, "SELECT count(*) FROM public.users WHERE role='admin'") >= 1,
          "Provision an admin user before login");
    }
    var readingDao = new ReadingDAO();
    assertNotNull(readingDao.latestDate(), "Seed readings should define an analysis date");
    var sites = readingDao.allSites(readingDao.latestDate());
    assertEquals(10, sites.size());
    var nonReference =
        sites.stream().filter(s -> !s.location().reference()).findFirst().orElseThrow();
    var nearest = new LocationDAO().nearestReference(nonReference.location().id());
    assertTrue(
        nearest.isPresent(),
        "A seeded non-reference site should have a monitored green reference nearby");
    assertTrue(nearest.get().distanceKm() > 0);
  }

  @Test
  void duplicateReadingInsertReportsZeroRowsOnSecondAttempt() throws Exception {
    assumeTrue(
        Boolean.getBoolean("uhims.integration.write"), "Write integration checks are opt-in");
    ReadingDAO dao = new ReadingDAO();
    var reference =
        new LocationDAO()
            .all().stream().filter(location -> location.reference()).findFirst().orElseThrow();
    Instant recordedAt = Instant.now().minusSeconds(10);
    TemperatureReading reading = new TemperatureReading(reference.id(), 25.0, recordedAt, "Manual");
    try {
      assertEquals(1, dao.add(reading));
      assertEquals(0, dao.add(reading));
    } finally {
      try (var connection = DatabaseConnection.open();
          var statement =
              connection.prepareStatement(
                  "DELETE FROM public.temperature_readings WHERE location_id=? AND recorded_at=?")) {
        statement.setLong(1, reference.id());
        statement.setTimestamp(2, java.sql.Timestamp.from(recordedAt));
        statement.executeUpdate();
      }
    }
  }

  @Test
  void databaseEnforcesRowSecurityAndReadingIntegrityBackstops() throws Exception {
    assumeTrue(
        Boolean.getBoolean("uhims.supabase.integration"),
        "Set -Duhims.supabase.integration=true to run against a configured project");
    try (var connection = DatabaseConnection.open()) {
      assertEquals(
          4,
          count(
              connection,
              "SELECT count(*) FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace "
                  + "WHERE n.nspname='public' AND c.relname IN "
                  + "('users','locations','temperature_readings','analysis_reports') "
                  + "AND c.relrowsecurity"));
      var location =
          new LocationDAO()
              .all().stream().filter(value -> value.reference()).findFirst().orElseThrow();
      try (var statement =
          connection.prepareStatement(
              "INSERT INTO public.temperature_readings(location_id,temperature_c,recorded_at,time_slot,source) "
                  + "VALUES (?, ?, now(), 'Afternoon', 'Manual')")) {
        statement.setLong(1, location.id());
        statement.setDouble(2, -500);
        assertThrows(java.sql.SQLException.class, statement::executeUpdate);
      }
      try (var statement =
          connection.prepareStatement(
              "INSERT INTO public.temperature_readings(location_id,temperature_c,recorded_at,time_slot,source) "
                  + "VALUES (?, 25, ?, 'Afternoon', 'Manual')")) {
        statement.setLong(1, location.id());
        statement.setTimestamp(2, java.sql.Timestamp.from(Instant.now().plusSeconds(3600)));
        assertThrows(java.sql.SQLException.class, statement::executeUpdate);
      }
    }
  }

  private long count(java.sql.Connection c, String sql) throws Exception {
    try (PreparedStatement p = c.prepareStatement(sql);
        ResultSet r = p.executeQuery()) {
      assertTrue(r.next());
      return r.getLong(1);
    }
  }
}
