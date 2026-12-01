package com.uhims.dao;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.uhims.config.DatabaseConnection;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import org.junit.jupiter.api.Test;

/** Read-only smoke check. Enable with -Duhims.supabase.integration=true. */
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

  private long count(java.sql.Connection c, String sql) throws Exception {
    try (PreparedStatement p = c.prepareStatement(sql);
        ResultSet r = p.executeQuery()) {
      assertTrue(r.next());
      return r.getLong(1);
    }
  }
}
